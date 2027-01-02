/* SPDX-License-Identifier: AGPL-3.0-or-later */
/* Resolve the Rust launcher layout functions from its own ELF bytes, never OTA offsets. */
#pragma once

#include "home_layout_unwind.h"
#include "nativehook/arm64_decode.h"
#include "nativehook/elf_image.h"
#include "nativehook/nhk_base.h"

#include <algorithm>
#include <array>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <optional>
#include <span>
#include <string_view>
#include <vector>

namespace home_layout::elf_targets {

struct Targets {
    uint64_t grid_config_initializer = 0;
    uint64_t grid_height = 0;
    uint64_t cell_count_x = 0;
    uint64_t cell_count_y = 0;
    // Optional: the launcher's single nav-bar-height resolver. Absent (0) when this
    // build no longer carries its needle; the hotseat-margin hook is skipped then,
    // while the grid hooks above stay usable.
    uint64_t resolve_dimen_px = 0;
};

struct Image {
    std::span<const std::byte> bytes;
    std::vector<nhk::elf::ProgramSegment> segments;
    std::span<const std::byte> unwind_header;
    uint64_t unwind_vaddr = 0;

    [[nodiscard]] std::optional<uint64_t> file_offset(uint64_t vaddr, size_t count) const {
        for (const auto &segment : segments) {
            if (segment.type != nhk::elf::kProgramTypeLoad || vaddr < segment.vaddr) continue;
            const uint64_t delta = vaddr - segment.vaddr;
            if (delta > segment.filesz || count > segment.filesz - delta) continue;
            if (!nhk::in_image(bytes.size(), segment.offset + delta, count)) return {};
            return segment.offset + delta;
        }
        return {};
    }

    [[nodiscard]] std::optional<uint32_t> word(uint64_t vaddr) const {
        const auto offset = file_offset(vaddr, 4);
        if (!offset) return {};
        return nhk::load_le32(bytes.data() + *offset);
    }

    [[nodiscard]] std::optional<unwind::FunctionBounds> bounds(uint64_t site) const {
        return unwind::lookup(unwind_header, unwind_vaddr, site);
    }
};

inline std::optional<Image> parse(std::span<const std::byte> bytes) {
    const auto segments = nhk::elf::parse_program_segments(bytes);
    if (!segments) return {};
    Image image{bytes, *segments, {}, 0};
    size_t headers = 0;
    for (const auto &segment : image.segments) {
        if (segment.type != 0x6474e550u) continue;
        if (!nhk::in_image(bytes.size(), segment.offset, segment.filesz)) return {};
        image.unwind_header = bytes.subspan(segment.offset, segment.filesz);
        image.unwind_vaddr = segment.vaddr;
        ++headers;
    }
    return headers == 1 ? std::optional<Image>(std::move(image)) : std::nullopt;
}

/* Match one complete log label, and refuse duplicate literals even in the same image. */
inline std::optional<uint64_t> unique_literal(const Image &image, std::string_view needle) {
    std::optional<uint64_t> found;
    for (const auto &segment : image.segments) {
        if (segment.type != nhk::elf::kProgramTypeLoad || segment.filesz < needle.size()
            || (segment.flags & nhk::elf::kFlagExecute) != 0
            || !nhk::in_image(image.bytes.size(), segment.offset, segment.filesz)) continue;
        const auto *begin = reinterpret_cast<const char *>(image.bytes.data() + segment.offset);
        const auto *end = begin + segment.filesz;
        const auto *at = begin;
        while ((at = std::search(at, end, needle.begin(), needle.end())) != end) {
            const uint64_t vaddr = segment.vaddr + static_cast<uint64_t>(at - begin);
            if (found) return {};
            found = vaddr;
            ++at;
        }
    }
    return found;
}

/* The launcher logger addresses the control byte immediately before its UTF-8 text. */
inline bool addresses_literal(uint64_t target, uint64_t literal) {
    return target <= literal && literal - target <= 4;
}

inline std::vector<uint64_t> reference_sites(const Image &image, uint64_t literal) {
    std::vector<uint64_t> sites;
    for (const auto &segment : image.segments) {
        if (segment.type != nhk::elf::kProgramTypeLoad
            || (segment.flags & nhk::elf::kFlagExecute) == 0
            || !nhk::in_image(image.bytes.size(), segment.offset, segment.filesz)) continue;
        for (uint64_t at = 0; at + 8 <= segment.filesz; at += 4) {
            const std::array<uint32_t, 2> pair{
                nhk::load_le32(image.bytes.data() + segment.offset + at),
                nhk::load_le32(image.bytes.data() + segment.offset + at + 4)};
            const auto target = nhk::arm64::decode_address_pair(pair, 0, segment.vaddr + at);
            if (target && addresses_literal(*target, literal)) sites.push_back(segment.vaddr + at + 4);
        }
    }
    return sites;
}

inline std::optional<unwind::FunctionBounds> unique_function(
    const Image &image, uint64_t literal) {
    std::optional<unwind::FunctionBounds> selected;
    for (const uint64_t site : reference_sites(image, literal)) {
        const auto bounds = image.bounds(site);
        if (!bounds) return {};
        if (selected && selected->begin != bounds->begin) return {};
        selected = bounds;
    }
    return selected;
}

/*
 * Resolve the Rust owner of the system animation-duration ratio independently of the grid
 * resolver.  The animation feature must keep working on an OTA where the grid log labels move.
 *
 * The log literal is only the first locator.  The candidate is accepted only when its unwind
 * bounds describe one reasonably-sized function which preserves the receiver in X19 and writes
 * the computed float to one decoded receiver field. That is the state transition established from 7719's
 * caller/callee analysis; refusing a changed shape is safer than writing an unrelated Rust object.
 */
inline std::optional<uint64_t> resolve_animation_duration_update(
    std::span<const std::byte> bytes) {
    const auto image = parse(bytes);
    if (!image) return {};
    const auto literal = unique_literal(*image, "update_anim_duration_ratio:duration_ratio=");
    if (!literal) return {};
    const auto function = unique_function(*image, *literal);
    if (!function || function->end <= function->begin) return {};
    const uint64_t size = function->end - function->begin;
    if (size < 0x80 || size > 0x400) return {};

    bool receiver = false;
    unsigned state_stores = 0;
    for (uint64_t site = function->begin; site + 4 <= function->end; site += 4) {
        const auto instruction = image->word(site);
        if (!instruction) return {};
        if (site - function->begin < 0x60 && *instruction == 0xaa0003f3u) {
            receiver = true; // MOV X19, X0
        }
        if((*instruction&0xffc003ffu)==0xbd000260u) {
            const auto field=((*instruction>>10)&4095)*4;
            if(field<8||field>4096)return {};
            ++state_stores; // STR S0,[X19,#current byte offset], never a remembered field.
        }
    }
    return receiver && state_stores==1 ? std::optional<uint64_t>(function->begin) : std::nullopt;
}

struct GetterShape {
    uint64_t lock = 0;
    uint64_t value = 0;
};

/* Two adjacent OnceLock getters share one lock and load neighbouring W0 values. */
inline std::optional<GetterShape> once_getter(const Image &image, uint64_t entry) {
    const auto first = image.word(entry);
    const auto second = image.word(entry + 4);
    const auto third = image.word(entry + 8);
    if (!first || !second || !third
        || (*first & 0xffc003ffu) != 0xd10003ffu  // SUB SP, SP, #imm
        || (*second & 0xffc07fffu) != 0xa9007bfdu // STP x29, x30, [SP,#imm]
        || (*third & 0xffc003ffu) != 0x910003fdu) return {};
    const auto lock_adrp = image.word(entry + 12);
    const auto lock_add = image.word(entry + 16);
    if (!lock_adrp || !lock_add) return {};
    const std::array<uint32_t, 2> pair{*lock_adrp, *lock_add};
    const auto lock = nhk::arm64::decode_address_pair(pair, 0, entry + 12);
    if (!lock) return {};
    std::optional<uint64_t> value;
    for (size_t index = 5; index < 32; ++index) {
        const auto instruction = image.word(entry + index * 4);
        if (!instruction || (*instruction & 0xffc003ffu) != 0xb9400120u) continue;
        const auto previous = image.word(entry + (index - 1) * 4);
        if (!previous || nhk::arm64::rd(*previous) != 9) continue;
        const auto page = nhk::arm64::decode_adrp(entry + (index - 1) * 4, *previous);
        if (!page) continue;
        const uint64_t at = *page + (((*instruction >> 10) & 0xfffu) * 4);
        if (value) return {};
        value = at;
    }
    return value ? std::optional<GetterShape>(GetterShape{*lock, *value}) : std::nullopt;
}

inline std::optional<Targets> resolve(std::span<const std::byte> bytes) {
    const auto image = parse(bytes);
    if (!image) return {};
    const auto grid_literal = unique_literal(*image, " cal_grid_size: x:");
    const auto height_literal = unique_literal(*image,
        " get_grid_height_with_search_and_indicator: square_hot_seat_cell_height:");
    if (!grid_literal || !height_literal) return {};
    const auto grid = unique_function(*image, *grid_literal);
    const auto height = unique_function(*image, *height_literal);
    if (!grid || !height || grid->begin == height->begin) return {};

    // The initializer calls the workspace-height rule and, on either side of that call,
    // the same cell-count-X fallback. The fallback's next unwind entry is Y. This
    // relationship is validated structurally; it is not a saved displacement.
    std::optional<uint64_t> height_call;
    std::vector<std::pair<uint64_t, uint64_t>> getter_calls;
    for (uint64_t site = grid->begin; site + 4 <= grid->end; site += 4) {
        const auto instruction = image->word(site);
        if (!instruction) return {};
        const auto target = nhk::arm64::branch_target(site, *instruction, true);
        if (!target) continue;
        if (*target == height->begin) {
            if (height_call) return {};
            height_call = site;
        }
        if (once_getter(*image, *target)) getter_calls.emplace_back(site, *target);
    }
    if (!height_call) return {};
    std::optional<uint64_t> x;
    for (const auto &[before_site, target] : getter_calls) {
        if (before_site >= *height_call || *height_call - before_site > 512) continue;
        bool after = false;
        for (const auto &call : getter_calls) {
            if (call.second == target && call.first > *height_call
                && call.first - *height_call <= 512) {
                after = true;
                break;
            }
        }
        if (!after) continue;
        if (x && *x != target) return {};
        x = target;
    }
    if (!x) return {};
    const auto x_bounds = image->bounds(*x + 4);
    const auto x_shape = once_getter(*image, *x);
    if (!x_bounds || !x_shape || x_bounds->begin != *x) return {};
    const uint64_t y = x_bounds->end;
    const auto y_shape = once_getter(*image, y);
    if (!y_shape || x_shape->lock != y_shape->lock
        || x_shape->value + sizeof(uint32_t) != y_shape->value) return {};

    // resolve_dimen_px is the launcher's only framework-dimen resolver that hardcodes
    // "navigation_bar_height" (21 bytes) inside its body, so hooking its return value
    // is scoped to that one resource by construction. Its log needle is unique: the
    // shorter " resolve_dimen_px: " is also a prefix of the other log label, while
    // this one (length-prefixed by \xc0\x1f in place, hence no trailing separator)
    // matches exactly one site.
    Targets targets{grid->begin, height->begin, *x, y, 0};
    const auto dimen_literal = unique_literal(*image, " resolve_dimen_px: resource_id:");
    if (dimen_literal) {
        const auto dimen = unique_function(*image, *dimen_literal);
        if (dimen && dimen->begin != grid->begin && dimen->begin != height->begin
            && dimen->begin != *x && dimen->begin != y) {
            targets.resolve_dimen_px = dimen->begin;
        }
    }
    return targets;
}

// The bottom strip is computed separately from the side-back rectangles and the indicator.
// Locate its dp-to-px conversion and require the result to be subtracted from screen height.
inline std::optional<uint64_t> swipe_height_site(const Image &image) {
    const auto label = unique_literal(image, "update_home_region home_region: ");
    if (!label) return {};
    const auto fn = unique_function(image, *label);
    if (!fn) return {};
    constexpr std::array<uint32_t, 9> conversion{
        0x1e2302c0, 0x1e220001, // ucvtf s0,w22; scvtf s1,w0
        0x52a86408, 0xb9400269, // 160.0f in w8; load current rectangle
        0x1e210800,             // fmul s0,s0,s1
        0x1e270101, 0x1e211800, // fmov s1,w8; fdiv s0,s0,s1
        0x1e380008, 0x4b080396  // fcvtzs w8,s0; sub w22,w28,w8
    };
    std::optional<uint64_t> site;
    for (auto pc = fn->begin; pc + sizeof(conversion) <= fn->end; pc += 4) {
        size_t i = 0;
        while (i < conversion.size() && image.word(pc + i * 4) == conversion[i]) ++i;
        if (i != conversion.size()) continue;
        if (site) return {};
        site = pc + sizeof(conversion) - 4 * sizeof(uint32_t);
    }
    return site;
}

struct SwipeRefresh {
    uint64_t entry;
    uint64_t runtime_state;
};

// The no-argument settings observer owns both monitor locks. Require its read of the
// gesture-line setting and its call through GestureInputMonitor to this exact region.
inline std::optional<SwipeRefresh> swipe_refresh(const Image &image, uint64_t conversion) {
    const auto region = image.bounds(conversion);
    if (!region) return {};
    constexpr std::string_view key = "hide_gesture_line";
    std::optional<SwipeRefresh> found;
    for (const auto &segment : image.segments) {
        if (segment.type != nhk::elf::kProgramTypeLoad || !(segment.flags & nhk::elf::kFlagExecute)
            || !nhk::in_image(image.bytes.size(), segment.offset, segment.filesz)) continue;
        for (uint64_t i = 8; i + 4 <= segment.filesz; i += 4) {
            const auto *p = image.bytes.data() + segment.offset + i;
            if (nhk::load_le32(p) != 0x52800222) continue; // mov w2, #17
            const auto pc = segment.vaddr + i;
            const std::array pair{nhk::load_le32(p - 8), nhk::load_le32(p - 4)};
            const auto literal = nhk::arm64::decode_address_pair(pair, 0, pc - 8);
            if (!literal || (pair[1] & 31) != 1) continue;
            const auto offset = image.file_offset(*literal, key.size());
            if (!offset || std::memcmp(image.bytes.data() + *offset, key.data(), key.size())) continue;
            const auto fn = image.bounds(pc);
            if (!fn || fn->end - fn->begin > 1024) continue;
            // No incoming arguments consumed before the runtime check.
            constexpr std::array<uint32_t, 4> frame{0xa9bd7bfd,0xf9000bf5,0xa9024ff4,0x910003fd};
            auto start = fn->begin;
            for (auto word : frame) {
                if (image.word(start) != word) break;
                start += 4;
            }
            if (start != fn->begin + sizeof(frame) || image.word(start + 8) != 0x88dffd08
                || (image.word(start + 12).value_or(0) & 0xff00001f) != 0x35000008) continue;
            const std::array state_pair{image.word(start).value_or(0), image.word(start+4).value_or(0)};
            const auto state = nhk::arm64::decode_address_pair(state_pair, 0, start);
            if (!state || (state_pair[1] & 31) != 8) continue;
            for (auto at = pc; at + 4 <= fn->end; at += 4) {
                if (image.word(at-4) != 0x1a9f07e2 || image.word(at-16) != 0x2a1303e1) continue;
                const auto call = nhk::arm64::branch_target(at, image.word(at).value_or(0), true);
                if (!call) continue;
                const auto monitor = image.bounds(*call);
                if (!monitor || monitor->begin != *call || monitor->end - *call > 512) continue;
                for (auto j = *call + 12; j + 4 <= monitor->end; j += 4) {
                    if (image.word(j-12) != 0x2a1403e1 || image.word(j-8) != 0x2a1303e2
                        || image.word(j-4) != 0x2a1f03e3
                        || nhk::arm64::branch_target(j, image.word(j).value_or(0), true) != region->begin) continue;
                    if (found) return {};
                    found = SwipeRefresh{fn->begin, *state};
                }
            }
        }
    }
    return found;
}

} // namespace home_layout::elf_targets
