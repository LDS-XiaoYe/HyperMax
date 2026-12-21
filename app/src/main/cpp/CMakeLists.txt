cmake_minimum_required(VERSION 3.22.1)
project(HyperMaxNative LANGUAGES CXX)

# Layout: nativehook/ holds the target-agnostic hook infrastructure; targets/
# holds the per-feature entry points and resolvers that bind it to one host.
# The root include dir keeps `nativehook/...` includes valid from any target.
# The library name is the LSPosed native-hook contract: it must match the
# `libHyperMaxNative.so` entry of META-INF/xposed/native_init.list and the
# `System.loadLibrary` name in NativeHomeHooksOS4.
add_library(HyperMaxNative SHARED
    nativehook/native_log.cpp
    nativehook/safe_mode.cpp
    targets/home/hyperceiler_home.cpp)

# The Dart-side trampolines are hand-written: they follow the Dart AOT register
# rules (x15 stack, x16/x17 scratch) rather than AAPCS, so the layout feature needs
# its own assembly sources independent of the dock option below.
enable_language(ASM)

target_sources(HyperMaxNative PRIVATE targets/home/home_layout_targets.cpp)
target_sources(HyperMaxNative PRIVATE targets/home/home_layout_config.cpp
    targets/home/home_local_config_channel.cpp
    targets/home/home_layout_hooks.cpp
    targets/home/home_gestures_os4.cpp
    targets/home/home_recents_haptic_runtime.cpp
    targets/home/home_native_vibrator.cpp
    targets/home/home_recent_cards_runtime.cpp
    targets/home/home_native_context.cpp
    targets/home/home_native_provider.cpp
    targets/home/home_native_input_probe.cpp
    targets/home/home_native_input_receive.cpp
    targets/home/home_native_provider_endpoint.cpp
    targets/home/home_native_extra_snapshot.cpp
    targets/home/home_native_glass_probe.cpp
    targets/home/home_native_unlock_transition.cpp
        targets/home/home_native_window_observer.cpp
    targets/home/home_native_keyguard.cpp
    targets/home/home_native_glass_client.cpp
    targets/home/home_native_glass_runtime.cpp
    targets/home/home_native_glass_motion.cpp
    targets/home/home_layout_dart_arm64.S
    targets/home/home_back_gesture_arm64.S)

# Launcher tweaks: the sign- and symbol-table-driven plan/apply path for the grid,
# icon-size and recents-clear features. Its files are third-party (Apache-2.0) and keep
# their own headers; the resolver locates every site from the image's own symbol table or
# from a signature that must match exactly once, so nothing here carries a fixed address.
enable_language(C)
set(HYPERCEILER_TWEAKS_DIR ${CMAKE_CURRENT_SOURCE_DIR}/targets/home/tweaks)
target_sources(HyperMaxNative PRIVATE
    ${HYPERCEILER_TWEAKS_DIR}/entry.cpp
    ${HYPERCEILER_TWEAKS_DIR}/blob.cpp
    ${HYPERCEILER_TWEAKS_DIR}/image.cpp
    ${HYPERCEILER_TWEAKS_DIR}/scanner.cpp
    ${HYPERCEILER_TWEAKS_DIR}/symtab.cpp
    ${HYPERCEILER_TWEAKS_DIR}/ht_plan.cpp
    ${HYPERCEILER_TWEAKS_DIR}/htcache.cpp
    ${HYPERCEILER_TWEAKS_DIR}/xz/xz_crc32.c
    ${HYPERCEILER_TWEAKS_DIR}/xz/xz_crc64.c
    ${HYPERCEILER_TWEAKS_DIR}/xz/xz_dec_lzma2.c
    ${HYPERCEILER_TWEAKS_DIR}/xz/xz_dec_stream.c)
# Third-party sources are held to the project's warning level only as far as they compile:
# their style is not this repository's to fix, and -Werror would otherwise block the build.
#
# But -Wno-everything also silences diagnostics that are on by default and that no group the project
# re-enables brings back - notably -Wnon-pod-varargs. That one is not style: it is what catches a
# std::string (any non-trivial object) reaching a %s conversion, which is undefined behaviour at
# runtime. Its absence is exactly how a std::string passed to snprintf in entry.cpp reached a device
# and trapped the launcher (SIGTRAP/BRKPT at entry.cpp:721, four deaths in three seconds, and the
# desktop then entered its own safe mode). Re-enable that class by name so this exemption stays about
# third-party style and never about correctness.
file(GLOB HYPERCEILER_TWEAKS_SOURCES
    ${HYPERCEILER_TWEAKS_DIR}/*.cpp ${HYPERCEILER_TWEAKS_DIR}/xz/*.c)
set_source_files_properties(${HYPERCEILER_TWEAKS_SOURCES} PROPERTIES
    COMPILE_OPTIONS "-Wno-everything;-Wnon-pod-varargs;-Wformat;-Werror=format-security")

option(HYPERCEILER_DOCK_NATIVE_MOTION "Dynamically resolve OS4 native recents animation" ON)
if(HYPERCEILER_DOCK_NATIVE_MOTION)
    target_sources(HyperMaxNative PRIVATE
        targets/home/dock_native_hooks.cpp
        targets/home/home_recent_statusbar.cpp
        targets/home/dock_native_motion.cpp
        targets/home/dock_native_motion_arm64.S)
    target_compile_definitions(HyperMaxNative PRIVATE HYPERCEILER_DOCK_NATIVE_MOTION=1)
endif()

target_compile_definitions(HyperMaxNative PRIVATE HYPERMAX_PACKAGE_ID="${HYPERMAX_PACKAGE_ID}")
target_include_directories(HyperMaxNative PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})

# The launcher scans the Dart image during startup. Keep debug symbols,
# but avoid running its instruction inventory loops at -O0 on the phone.
set_property(SOURCE targets/home/home_layout_hooks.cpp APPEND PROPERTY
    COMPILE_OPTIONS "$<$<CONFIG:Debug>:-O1>")

target_compile_features(HyperMaxNative PRIVATE cxx_std_20)
target_compile_options(HyperMaxNative PRIVATE
    -Wall
    -Wextra
    -Werror
    -fvisibility=hidden
)

target_link_libraries(HyperMaxNative PRIVATE android binder_ndk log)
