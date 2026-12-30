/* SPDX-License-Identifier: AGPL-3.0-or-later */
// g++ -std=c++20 -O2 -I../../app/src/main/cpp launcher_apk_test.cpp -o /tmp/launcher-test
// /tmp/launcher-test MiuiHome.apk
#include "nativehook/native_image.h"
#include "targets/home/home_icon_bloom.h"
#include "targets/home/home_recent_dart_scene.h"
#include "targets/home/home_recents_haptic_resolver.h"
#include "targets/home/home_shortcut_actions.h"
#include <cassert>
#include <iostream>

int main(int argc, char** argv) {
    using namespace home_layout::features;
    if (argc != 2) return 2;
    const auto entry = nhk::zip_stored_entry(argv[1], "libapp.so");
    assert(entry && entry->second && entry->second <= kMaxLauncherImageBytes);
    std::ifstream apk(argv[1], std::ios::binary);
    std::vector<std::byte> bytes(entry->second);
    apk.seekg(entry->first);
    apk.read(reinterpret_cast<char*>(bytes.data()), bytes.size());
    assert(apk);
    const auto code = Code::parse(bytes);
    assert(code);
    const auto bloom = icon_bloom(*code);
    assert(bloom.enabled && bloom.update && bloom.thread_table && bloom.ease_slot && bloom.ease_field);
    const auto plan = home_layout::haptic::resolve(*code);
    assert(plan && plan->site_mask == (plan->shared_list ? 0x77u : 0x7fu));
    for (unsigned i = 0; i < plan->sites.size(); ++i) {
        if (!(plan->site_mask & (1u << i))) continue;
        home_dynamic::Body words;
        assert(code->prefix(plan->sites[i], 4, words));
        for (auto w : words) assert((w & 0xfc000000u) != 0x94000000u);
    }
    const auto scene = home_recent_bar::dart_scene::resolve(*code);
    assert(scene && home_recent_bar::dart_scene::replay_words(*code, *scene));
    assert(shortcut_actions::resolve_share_apk(*code));
    assert(shortcut_actions::resolve_share_apk_click(*code));
    std::cout << "PASS libapp.so bytes=" << bytes.size() << " haptic mask=" << plan->site_mask
              << " bloom, overview and APK sharing resolved\n";
}
