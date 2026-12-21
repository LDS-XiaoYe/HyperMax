// SPDX-License-Identifier: AGPL-3.0-or-later
#include <QnnInterface.h>
#include <System/QnnSystemInterface.h>
#include <android/bitmap.h>
#include <android/log.h>
#include <arm_neon.h>
#include <algorithm>
#include <cmath>
#include <thread>
#include <vector>
#include <android/asset_manager_jni.h>
#include <memory>

namespace {
constexpr int side = 512;
constexpr int grid = 256;
constexpr int levels = 32;
constexpr int channels = levels * 12;
constexpr size_t modelSize = 39452672;
using Buffer = std::vector<uint16_t>;

struct Session {
    const QNN_INTERFACE_VER_TYPE* api = nullptr;
    const QNN_SYSTEM_INTERFACE_VER_TYPE* system = nullptr;
    QnnSystemContext_Handle_t metadata = nullptr;
    Qnn_BackendHandle_t backend = nullptr;
    Qnn_DeviceHandle_t device = nullptr;
    Qnn_ContextHandle_t context = nullptr;
    ~Session() {
        if (context) api->contextFree(context, nullptr);
        if (device) api->deviceFree(device);
        if (backend) api->backendFree(backend);
        if (metadata) system->systemContextFree(metadata);
    }
};

#define CHECK_QNN(call) do { auto rc = (call); if (rc) { \
    __android_log_print(ANDROID_LOG_ERROR, "HM.M10R", "%s failed %llu", #call, (unsigned long long)rc); \
    return false; } } while (0)

bool tensor(Qnn_Tensor_t& t, Buffer& buffer, unsigned size, unsigned depth) {
    auto& v = t.v1;
    if (t.version != QNN_TENSOR_VERSION_1 || v.dataType != QNN_DATATYPE_UFIXED_POINT_16 ||
        v.rank != 4 || v.dimensions[0] != 1 || v.dimensions[1] != size ||
        v.dimensions[2] != size || v.dimensions[3] != depth ||
        v.quantizeParams.quantizationEncoding != QNN_QUANTIZATION_ENCODING_SCALE_OFFSET) return false;
    v.memType = QNN_TENSORMEMTYPE_RAW;
    v.clientBuf = {buffer.data(), uint32_t(buffer.size() * sizeof(uint16_t))};
    return true;
}

bool infer(void* model, Buffer& input, Buffer& output, Qnn_ScaleOffset_t& quant) {
    Session s;
    const QnnSystemInterface_t** systems;
    const QnnInterface_t** providers;
    uint32_t count = 0;
    CHECK_QNN(QnnSystemInterface_getProviders(&systems, &count));
    if (!count) return false;
    s.system = &systems[0]->QNN_SYSTEM_INTERFACE_VER_NAME;
    CHECK_QNN(s.system->systemContextCreate(&s.metadata));
    const QnnSystemContext_BinaryInfo_t* meta = nullptr;
    Qnn_ContextBinarySize_t length;
    CHECK_QNN(s.system->systemContextGetBinaryInfo(s.metadata, model, modelSize, &meta, &length));
    if (!meta || meta->version != QNN_SYSTEM_CONTEXT_BINARY_INFO_VERSION_3) return false;
    const auto& m = meta->contextBinaryInfoV3;
    if (m.numGraphs != 1 || m.graphs->version != QNN_SYSTEM_CONTEXT_GRAPH_INFO_VERSION_3) return false;
    const auto& g = m.graphs->graphInfoV3;
    if (g.numGraphInputs != 1 || g.numGraphOutputs != 1) return false;
    auto in = g.graphInputs[0], out = g.graphOutputs[0];
    if (!tensor(in, input, side, 3) || !tensor(out, output, grid, channels)) return false;
    quant = out.v1.quantizeParams.scaleOffsetEncoding;
    CHECK_QNN(QnnInterface_getProviders(&providers, &count));
    if (!count) return false;
    s.api = &providers[0]->QNN_INTERFACE_VER_NAME;
    CHECK_QNN(s.api->backendCreate(nullptr, nullptr, &s.backend));
    CHECK_QNN(s.api->deviceCreate(nullptr, nullptr, &s.device));
    CHECK_QNN(s.api->contextCreateFromBinary(s.backend, s.device, nullptr, model, modelSize, &s.context, nullptr));
    Qnn_GraphHandle_t graph;
    CHECK_QNN(s.api->graphRetrieve(s.context, g.graphName, &graph));
    CHECK_QNN(s.api->graphExecute(graph, &in, 1, &out, 1, nullptr, nullptr));
    __android_log_print(ANDROID_LOG_INFO, "HM.M10R", "Executed %s", g.graphName);
    return true;
}

// Area-average sRGB to the model's normalized 16-bit input, without cropping.
Buffer downsample(const uint8_t* pixels, int w, int h, int stride) {
    Buffer input(side * side * 3);
    for (int y = 0; y < side; ++y) for (int x = 0; x < side; ++x) {
        int x0 = x*w, x1 = x0+w, y0 = y*h, y1 = y0+h;
        uint64_t sum[3] = {};
        for (int j = y0/side; j*side < y1; ++j) {
            int dy = std::min((j+1)*side, y1) - std::max(j*side, y0);
            for (int i = x0/side; i*side < x1; ++i) {
                int dx = std::min((i+1)*side, x1) - std::max(i*side, x0);
                auto p = pixels + j*stride + i*4;
                for (int c = 0; c < 3; ++c) sum[c] += p[c] * dx * dy;
            }
        }
        for (int c = 0; c < 3; ++c)
            input[(y*side+x)*3+c] = (sum[c]*257 + w*h/2)/(w*h);
    }
    return input;
}

struct Axis {
    int lo, hi;
    float weight;
    Axis(float t, int n, int step) {
        float p = std::clamp(t*n - .5f, 0.f, float(n-1));
        int i = int(p);
        lo = i * step;
        hi = std::min(i+1, n-1) * step;
        weight = p-i;
    }
};

inline float32x4_t mix(float32x4_t a, float32x4_t b, float w) {
    return vfmaq_n_f32(a, vsubq_f32(b,a), w);
}

// Each 256x256 grid point holds 32 intensity slices of a 3x4 affine RGB transform.
// Use each channel's own guide value and apply it to the full-resolution source.
double apply(uint8_t* pixels, int width, int height, int stride, const Buffer& coeff, Qnn_ScaleOffset_t q) {
    std::vector<Axis> xs, guides;
    for (int x = 0; x < width; ++x) xs.emplace_back((x+.5f)/width, grid, channels);
    for (int i = 0; i < 256; ++i)
        guides.emplace_back(std::log1p(.001f*i/255)/std::log1p(.001f), levels, 12);
    constexpr int workers = 4;
    uint64_t delta[workers] = {};
    auto stripe = [&](int k) {
        uint64_t diff = 0;
        for (int y = height*k/workers; y < height*(k+1)/workers; ++y) {
            Axis v((y+.5f)/height, grid, grid*channels);
            auto p = pixels + y*stride;
            for (auto u : xs) {
                float32x4_t rgb = {float(p[0]),float(p[1]),float(p[2]),255.f};
                for (int c = 0; c < 3; ++c) {
                    auto z = guides[p[c]];
                    auto slice = [&](int pos) {
                        auto load = [&](int i) {
                            return vcvtq_f32_u32(vmovl_u16(vld1_u16(coeff.data()+pos+i+c*4)));
                        };
                        return mix(load(z.lo),load(z.hi),z.weight);
                    };
                    auto a = mix(slice(v.lo+u.lo),slice(v.lo+u.hi),u.weight);
                    auto b = mix(slice(v.hi+u.lo),slice(v.hi+u.hi),u.weight);
                    auto mat = vaddq_f32(mix(a,b,v.weight),vdupq_n_f32(float(q.offset)));
                    float value = vaddvq_f32(vmulq_f32(rgb,mat))*q.scale;
                    int result = int(std::clamp(value + .5f, 0.f, 255.f));
                    diff += std::abs(result - p[c]);
                    p[c] = result;
                }
                p+=4;
            }
        }
        delta[k] = diff;
    };
    std::thread threads[workers-1];
    for (int i=1; i<workers; ++i) threads[i-1]=std::thread(stripe,i);
    stripe(0);
    for (auto& t:threads) t.join();
    return double(delta[0]+delta[1]+delta[2]+delta[3])/(3*width*height);
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_hypermax_m10r_RenderProvider_render(JNIEnv* env, jclass, jobject bitmap, jobject assets, jboolean low) {
    AndroidBitmapInfo info{};
    if (AndroidBitmap_getInfo(env,bitmap,&info) || info.format != ANDROID_BITMAP_FORMAT_RGBA_8888)
        return false;
    // Inflate only the selected model. Release it before processing the full-resolution pixels.
    auto manager = AAssetManager_fromJava(env, assets);
    const char* name = low ? "styletrans_low_m10r.bin" : "styletrans_high_m10r.bin";
    std::unique_ptr<AAsset, decltype(&AAsset_close)> asset(
        AAssetManager_open(manager, name, AASSET_MODE_BUFFER), AAsset_close);
    if (!asset || AAsset_getLength64(asset.get()) != modelSize) return false;
    const void* model = AAsset_getBuffer(asset.get());
    if (!model) return false;
    void* data = nullptr;
    if (AndroidBitmap_lockPixels(env,bitmap,&data) != ANDROID_BITMAP_RESULT_SUCCESS) return false;
    auto pixels = static_cast<uint8_t*>(data);
    auto input = downsample(pixels,info.width,info.height,info.stride);
    Buffer output(grid*grid*channels);
    Qnn_ScaleOffset_t quant{};
    bool ok = infer(const_cast<void*>(model),input,output,quant);
    asset.reset();
    if (ok) {
        const auto range = std::minmax_element(output.begin(),output.end());
        ok = *range.first != *range.second &&
             apply(pixels,info.width,info.height,info.stride,output,quant) > .5;
    }
    AndroidBitmap_unlockPixels(env,bitmap);
    return ok;
}
