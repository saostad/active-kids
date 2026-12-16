cmake_minimum_required(VERSION 3.22.1)
project(genesis_jni C)

if(NOT DEFINED GENPLUS_DIR)
    message(FATAL_ERROR "GENPLUS_DIR must point to extracted Genesis-Plus-GX sources")
endif()

set(LIBRETRO_DIR "${GENPLUS_DIR}/libretro")
set(LIBRETRO_COMM_DIR "${LIBRETRO_DIR}/libretro-common")
set(TREMOR_SRC_DIR "${GENPLUS_DIR}/core/sound/tremor")

set(GENPLUS_SRC_DIRS
    "${GENPLUS_DIR}/core"
    "${GENPLUS_DIR}/core/z80"
    "${GENPLUS_DIR}/core/m68k"
    "${GENPLUS_DIR}/core/ntsc"
    "${GENPLUS_DIR}/core/sound"
    "${GENPLUS_DIR}/core/sound/minimp3"
    "${GENPLUS_DIR}/core/input_hw"
    "${GENPLUS_DIR}/core/cd_hw"
    "${GENPLUS_DIR}/core/cart_hw"
    "${GENPLUS_DIR}/core/cart_hw/svp"
    "${TREMOR_SRC_DIR}"
)

set(GENPLUS_SOURCES "")
foreach(dir ${GENPLUS_SRC_DIRS})
    file(GLOB dir_sources "${dir}/*.c")
    list(APPEND GENPLUS_SOURCES ${dir_sources})
endforeach()
list(REMOVE_ITEM GENPLUS_SOURCES "${GENPLUS_DIR}/core/m68k/m68kcpu.c")

list(APPEND GENPLUS_SOURCES
    "${LIBRETRO_COMM_DIR}/streams/file_stream.c"
    "${LIBRETRO_COMM_DIR}/streams/file_stream_transforms.c"
    "${LIBRETRO_COMM_DIR}/compat/fopen_utf8.c"
    "${LIBRETRO_COMM_DIR}/compat/compat_snprintf.c"
    "${LIBRETRO_COMM_DIR}/compat/compat_strl.c"
    "${LIBRETRO_COMM_DIR}/compat/compat_strcasestr.c"
    "${LIBRETRO_COMM_DIR}/compat/compat_posix_string.c"
    "${LIBRETRO_COMM_DIR}/encodings/encoding_utf.c"
    "${LIBRETRO_COMM_DIR}/file/file_path.c"
    "${LIBRETRO_COMM_DIR}/file/retro_dirent.c"
    "${LIBRETRO_COMM_DIR}/lists/string_list.c"
    "${LIBRETRO_COMM_DIR}/lists/dir_list.c"
    "${LIBRETRO_COMM_DIR}/memmap/memalign.c"
    "${LIBRETRO_COMM_DIR}/string/stdstring.c"
    "${LIBRETRO_COMM_DIR}/vfs/vfs_implementation.c"
    "${LIBRETRO_DIR}/libretro.c"
    "${CMAKE_CURRENT_SOURCE_DIR}/m68kcpu_wrapper.c"
    "${CMAKE_CURRENT_SOURCE_DIR}/genesis_jni.c"
)

add_library(genesis_jni SHARED ${GENPLUS_SOURCES})

target_include_directories(genesis_jni PRIVATE
    ${GENPLUS_SRC_DIRS}
    "${LIBRETRO_DIR}"
    "${LIBRETRO_COMM_DIR}/include"
)

target_compile_definitions(genesis_jni PRIVATE
    USE_16BPP_RENDERING
    FRONTEND_SUPPORTS_RGB565
    LSB_FIRST
    BYTE_ORDER=LITTLE_ENDIAN
    ALIGN_LONG
    ALIGN_WORD
    HAVE_ZLIB
    USE_LIBTREMOR
    USE_PER_SOUND_CHANNELS_CONFIG
    __LIBRETRO__
    USE_LIBRETRO_VFS
    M68K_OVERCLOCK_SHIFT=20
    Z80_OVERCLOCK_SHIFT=20
    HAVE_YM3438_CORE
    HAVE_OPLL_CORE
    MAXROMSIZE=16777216
    "INLINE=static inline"
    NDEBUG
)

target_compile_options(genesis_jni PRIVATE
    -O2
    -Wno-unused-variable
    -Wno-unused-function
    -Wno-sign-compare
    -Wno-pointer-sign
    -Wno-implicit-function-declaration
    -Wno-incompatible-pointer-types
)

target_link_libraries(genesis_jni
    z
    m
    log
)

add_library(pose_input SHARED pose_input.c)
target_compile_options(pose_input PRIVATE -O3 -ffp-contract=off)
target_link_libraries(pose_input jnigraphics)
