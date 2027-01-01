cmake_minimum_required(VERSION 3.22)
project(infiniplay LANGUAGES C CXX ASM)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
get_filename_component(PLAY_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../.." ABSOLUTE)
include("${PLAY_ROOT}/build/native-source/quicknes-sources.cmake")
include("${PLAY_ROOT}/build/native-source/gambatte-sources.cmake")
add_library(quicknes SHARED ${QUICKNES_SOURCES})
target_include_directories(quicknes PRIVATE "${PLAY_ROOT}/third_party/quicknes" "${PLAY_ROOT}/third_party/quicknes/nes_emu" "${PLAY_ROOT}/third_party/quicknes/libretro" "${PLAY_ROOT}/third_party/quicknes/libretro/libretro-common/include")
target_compile_definitions(quicknes PRIVATE __LIBRETRO__ NDEBUG)
add_library(gambatte SHARED ${GAMBATTE_SOURCES})
set(GB "${PLAY_ROOT}/third_party/gambatte")
target_include_directories(gambatte PRIVATE "${GB}/libgambatte/src" "${GB}/libgambatte/include" "${GB}/common" "${GB}/common/resample" "${GB}/libgambatte/libretro" "${GB}/libgambatte/libretro-common/include")
target_compile_definitions(gambatte PRIVATE __LIBRETRO__ HAVE_STDINT_H HAVE_INTTYPES_H CC_RESAMPLER_NO_HIGHPASS VIDEO_RGB565 HAVE_STRL VFS_FRONTEND NDEBUG)
include("${PLAY_ROOT}/build/native-source/fceumm-sources.cmake")
list(FILTER FCEUMM_SOURCES EXCLUDE REGEX "/src/fds\\.c$|/drivers/libretro/libretro\\.c$")
add_library(fceumm SHARED ${FCEUMM_SOURCES} fds_adapter.c fceumm_adapter.c)
set(FC "${PLAY_ROOT}/third_party/fceumm/src")
target_include_directories(fceumm PRIVATE "${FC}" "${FC}/input" "${FC}/boards" "${FC}/drivers/libretro" "${FC}/drivers/libretro/libretro-common/include")
target_compile_definitions(fceumm PRIVATE __LIBRETRO__ FCEU_VERSION_NUMERIC=9900 FRONTEND_SUPPORTS_RGB565 HAVE_STRL VFS_FRONTEND)
target_link_libraries(fceumm PRIVATE m)
include("${PLAY_ROOT}/build/native-source/extra-cores.cmake")
find_package(Python3 REQUIRED COMPONENTS Interpreter)
# Generate an app-owned JAXE frontend adapter. The pinned upstream checkout is read-only.
set(JAXE_AUTO_FRONTEND "${CMAKE_CURRENT_BINARY_DIR}/jaxe-libretro-auto.c")
execute_process(COMMAND "${Python3_EXECUTABLE}" "${PLAY_ROOT}/scripts/prepare-chip8-core.py"
    "${PLAY_ROOT}/third_party/jaxe/src/libretro.c" "${JAXE_AUTO_FRONTEND}"
    RESULT_VARIABLE JAXE_ADAPTER_RESULT)
if(NOT JAXE_ADAPTER_RESULT EQUAL 0)
    message(FATAL_ERROR "Could not prepare the app-owned CHIP-8 timing adapter")
endif()
get_target_property(JAXE_SOURCES jaxe SOURCES)
list(FILTER JAXE_SOURCES EXCLUDE REGEX "/third_party/jaxe/src/libretro\.c$")
set_property(TARGET jaxe PROPERTY SOURCES ${JAXE_SOURCES} "${JAXE_AUTO_FRONTEND}")
target_include_directories(jaxe PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}")
# Build an app-owned Cadmium source view that exposes its private key-wait bits
# to the Libretro serializer. The hash-locked upstream files remain untouched.
set(CADMIUM_AUTO_DIR "${CMAKE_CURRENT_BINARY_DIR}/cadmium-auto")
execute_process(COMMAND "${Python3_EXECUTABLE}" "${PLAY_ROOT}/scripts/prepare-cadmium-core.py"
    "${PLAY_ROOT}/third_party/cadmium/chip8rsm8k1detail.hpp"
    "${PLAY_ROOT}/third_party/cadmium/chip8rsm8k1detail.cpp" "${CADMIUM_AUTO_DIR}"
    RESULT_VARIABLE CADMIUM_ADAPTER_RESULT)
if(NOT CADMIUM_ADAPTER_RESULT EQUAL 0)
    message(FATAL_ERROR "Could not prepare the app-owned Mega-Chip save-state adapter")
endif()
# Build an app-owned VeMUlator source view with a complete frontend serializer.
set(VEMU_AUTO_DIR "${CMAKE_CURRENT_BINARY_DIR}/vemulator-auto")
execute_process(COMMAND "${Python3_EXECUTABLE}" "${PLAY_ROOT}/scripts/prepare-vemulator-core.py"
    "${PLAY_ROOT}/third_party/vemulator" "${PLAY_ROOT}/build/native-source/vmu-main.cpp" "${VEMU_AUTO_DIR}"
    RESULT_VARIABLE VEMU_ADAPTER_RESULT)
if(NOT VEMU_ADAPTER_RESULT EQUAL 0)
    message(FATAL_ERROR "Could not prepare the app-owned VeMUlator save-state adapter")
endif()
get_target_property(VEMU_SOURCES vemulator SOURCES)
list(FILTER VEMU_SOURCES EXCLUDE REGEX "/build/native-source/vmu-main\.cpp$")
set_property(TARGET vemulator PROPERTY SOURCES ${VEMU_SOURCES}
    "${VEMU_AUTO_DIR}/main.cpp" "${CMAKE_CURRENT_SOURCE_DIR}/vmu_snapshot.cpp")
target_include_directories(vemulator BEFORE PRIVATE "${VEMU_AUTO_DIR}")
add_library(cadmium_mega SHARED megachip_adapter.cpp
    "${CADMIUM_AUTO_DIR}/chip8rsm8k1detail.cpp"
    "${PLAY_ROOT}/third_party/cadmium/chip8rsm8k1tables.cpp")
set_property(TARGET cadmium_mega PROPERTY CXX_STANDARD 20)
target_include_directories(cadmium_mega PRIVATE "${CADMIUM_AUTO_DIR}"
    "${PLAY_ROOT}/third_party/cadmium"
    "${PLAY_ROOT}/third_party/jaxe/src/deps/libretro-common/include")

target_include_directories(pcsx PRIVATE "${PLAY_ROOT}/third_party/pcsx")
target_compile_definitions(pcsx PRIVATE Z7_ST ZSTD_DISABLE_ASM)
set_source_files_properties("${PLAY_ROOT}/third_party/pcsx/plugins/gpu_neon/psx_gpu_if.c"
    PROPERTIES COMPILE_DEFINITIONS "NEON_BUILD;TEXTURE_CACHE_4BPP;TEXTURE_CACHE_8BPP;SIMD_BUILD")
set_source_files_properties("${PLAY_ROOT}/third_party/pcsx/plugins/gpu_neon/psx_gpu/psx_gpu_simd.c"
    PROPERTIES COMPILE_DEFINITIONS SIMD_BUILD)
target_compile_options(pcsx PRIVATE -Wno-error=implicit-function-declaration)
target_link_libraries(pcsx PRIVATE dl log)
target_compile_options(desmume PRIVATE -Wno-c++11-narrowing)
target_link_libraries(mupen64plus PRIVATE GLESv2 EGL dl log)
target_link_options(mupen64plus PRIVATE "-Wl,--version-script=${PLAY_ROOT}/third_party/mupen64plus/libretro/link.T")
target_include_directories(pcsx BEFORE PRIVATE "${PLAY_ROOT}/build/native-source")
# Upstream's assembler offsets must be generated with the target compiler and flags.
get_target_property(MUPEN_OPTIONS mupen64plus COMPILE_OPTIONS)
add_library(mupen_offsets OBJECT "${PLAY_ROOT}/third_party/mupen64plus/mupen64plus-core/src/asm_defines/asm_defines.c")
target_compile_options(mupen_offsets PRIVATE ${MUPEN_OPTIONS})
set(MUPEN_OFFSETS "${CMAKE_CURRENT_BINARY_DIR}/mupen-abi")
file(MAKE_DIRECTORY "${MUPEN_OFFSETS}")
find_package(Python3 REQUIRED COMPONENTS Interpreter)
add_custom_command(OUTPUT "${MUPEN_OFFSETS}/asm_defines_gas.h"
    COMMAND "${Python3_EXECUTABLE}" "${PLAY_ROOT}/scripts/mupen-asm-defines.py"
        $<TARGET_OBJECTS:mupen_offsets> "${MUPEN_OFFSETS}/asm_defines_gas.h"
    DEPENDS mupen_offsets $<TARGET_OBJECTS:mupen_offsets> "${PLAY_ROOT}/scripts/mupen-asm-defines.py")
add_custom_target(mupen_abi DEPENDS "${MUPEN_OFFSETS}/asm_defines_gas.h")
add_dependencies(mupen64plus mupen_abi)
target_include_directories(mupen64plus BEFORE PRIVATE "${MUPEN_OFFSETS}")


# Use mGBA's supported CMake target without desktop frontends or host-only dependencies.
function(play_add_mgba)
    set(LIBMGBA_ONLY OFF)
    set(BUILD_LIBRETRO ON CACHE BOOL "" FORCE)
    set(SKIP_LIBRARY ON CACHE BOOL "" FORCE)
    set(DISABLE_DEPS ON CACHE BOOL "" FORCE)
    foreach(option BUILD_QT BUILD_SDL BUILD_SHARED BUILD_STATIC BUILD_LTO BUILD_GL BUILD_GLES2 BUILD_GLES3
            BUILD_TEST BUILD_SUITE BUILD_CINEMA BUILD_PERF BUILD_HEADLESS BUILD_EXAMPLE BUILD_PYTHON
            ENABLE_DEBUGGERS ENABLE_GDB_STUB ENABLE_SCRIPTING USE_LUA USE_FFMPEG USE_LIBZIP USE_MINIZIP
            USE_PNG USE_ZLIB USE_LZMA USE_SQLITE3 USE_ELF USE_DISCORD_RPC USE_JSON_C USE_FREETYPE USE_EPOXY)
        set(${option} OFF CACHE BOOL "" FORCE)
    endforeach()
    add_subdirectory("${PLAY_ROOT}/third_party/mgba" "mgba")
    set_target_properties(mgba_libretro PROPERTIES OUTPUT_NAME mgba PREFIX "lib")
endfunction()
play_add_mgba()
get_target_property(NGP_SOURCES ngp SOURCES)
list(FILTER NGP_SOURCES EXCLUDE REGEX "/third_party/ngp/libretro\\.c$")
set_property(TARGET ngp PROPERTY SOURCES ${NGP_SOURCES} "${CMAKE_CURRENT_SOURCE_DIR}/ngp_adapter.c")
get_target_property(PCE_SOURCES pce SOURCES)
list(FILTER PCE_SOURCES EXCLUDE REGEX "/third_party/pce/libretro\\.c$")
set_property(TARGET pce PROPERTY SOURCES ${PCE_SOURCES} "${CMAKE_CURRENT_SOURCE_DIR}/pce_adapter.c")
target_link_libraries(atari800 PRIVATE log)
target_compile_definitions(picodrive PRIVATE Z7_ST ZSTD_DISABLE_ASM USE_TREMOR)
target_include_directories(picodrive PRIVATE "${PLAY_ROOT}/third_party/picodrive/platform/common/tremor" "${PLAY_ROOT}/third_party/picodrive/pico/cd/libchdr/deps/zstd-1.5.6/lib")
target_compile_options(picodrive PRIVATE -fno-strict-aliasing)
set(HOST "${PLAY_ROOT}/third_party/libretrodroid/libretrodroid/src/main/cpp")
add_subdirectory("${HOST}" "host")
get_target_property(HOST_SOURCES libretrodroid SOURCES)
list(FILTER HOST_SOURCES EXCLUDE REGEX "^(audio|video|input|environment|libretrodroid)\\.cpp$")
set_property(TARGET libretrodroid PROPERTY SOURCES ${HOST_SOURCES} "${PLAY_ROOT}/build/native-source/audio.cpp" "${PLAY_ROOT}/build/native-source/video.cpp" "${PLAY_ROOT}/build/native-source/input.cpp" "${PLAY_ROOT}/build/native-source/environment.cpp" "${PLAY_ROOT}/build/native-source/libretrodroid.cpp" "${CMAKE_CURRENT_SOURCE_DIR}/play_touch_input.cpp" "${CMAKE_CURRENT_SOURCE_DIR}/play_diagnostics.cpp" "${CMAKE_CURRENT_SOURCE_DIR}/play_private_vfs.cpp")
target_compile_options(libretrodroid PRIVATE "$<$<COMPILE_LANGUAGE:CXX>:-include>" "$<$<COMPILE_LANGUAGE:CXX>:functional>")
target_include_directories(libretrodroid PRIVATE "${HOST}" "${CMAKE_CURRENT_SOURCE_DIR}")
foreach(core vemulator vecx jaguar opera saturn jaxe cadmium_mega quicknes gambatte fceumm libretrodroid genesis picodrive pce handy stella atari800 prosystem snes9x vb geolith ngp wswan mgba_libretro pcsx desmume mupen64plus)
    target_compile_options(${core} PRIVATE -O2)
    target_link_options(${core} PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--no-undefined")
endforeach()
if(PLAY_TERMUX)
    target_include_directories(libretrodroid PRIVATE "${PLAY_JNI_INCLUDE}")
    target_link_directories(libretrodroid PRIVATE /system/lib64)
    foreach(core vemulator vecx jaguar opera saturn jaxe cadmium_mega quicknes gambatte fceumm libretrodroid genesis picodrive pce handy stella atari800 prosystem snes9x vb geolith ngp wswan mgba_libretro pcsx desmume mupen64plus)
        target_link_directories(${core} PRIVATE /system/lib64 "${PLAY_JNI_INCLUDE}/../lib")
    endforeach()
endif()

# Vulkan-only Libretro cores keep the existing GLES presentation/overlay path.
target_sources(libretrodroid PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/play_vulkan.cpp" "${CMAKE_CURRENT_SOURCE_DIR}/play_frame_stats.cpp" "${CMAKE_CURRENT_SOURCE_DIR}/play_vmu_bridge.cpp")
target_include_directories(libretrodroid PRIVATE "${PLAY_ROOT}/third_party/xemu/ui" "${PLAY_ROOT}/third_party/citra/externals/vulkan-headers/include")
target_link_libraries(libretrodroid vulkan)
