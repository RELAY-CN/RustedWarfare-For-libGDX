cmake_minimum_required(VERSION 3.24)
project(rw_rmlui LANGUAGES C CXX)

include(FetchContent)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(CMAKE_MSVC_RUNTIME_LIBRARY "MultiThreaded$<$<CONFIG:Debug>:Debug>")
if(MSVC)
    # 源码统一为 UTF-8，不依赖构建机的系统代码页。
    add_compile_options(/utf-8)
endif()
if(NOT MSVC)
    # 按函数与数据分段，供链接时回收未引用代码；NDK 工具链默认附带 -g，发行库在链接时剥离符号。
    add_compile_options(-ffunction-sections -fdata-sections)
endif()
set(RMLUI_SAMPLES OFF CACHE BOOL "" FORCE)
set(RMLUI_TESTS OFF CACHE BOOL "" FORCE)
set(BUILD_TESTING OFF CACHE BOOL "" FORCE)
set(RMLUI_LUA_BINDINGS OFF CACHE BOOL "" FORCE)
set(RMLUI_LOTTIE_PLUGIN OFF CACHE BOOL "" FORCE)
set(RMLUI_SVG_PLUGIN OFF CACHE BOOL "" FORCE)
set(RMLUI_FONT_ENGINE freetype CACHE STRING "" FORCE)

# 所有发行架构均自带字体引擎，避免用户再选择或安装同架构的 FreeType。
set(FT_DISABLE_ZLIB ON CACHE BOOL "" FORCE)
set(FT_DISABLE_BZIP2 ON CACHE BOOL "" FORCE)
set(FT_DISABLE_PNG ON CACHE BOOL "" FORCE)
set(FT_DISABLE_HARFBUZZ ON CACHE BOOL "" FORCE)
set(FT_DISABLE_BROTLI ON CACHE BOOL "" FORCE)
FetchContent_Declare(freetype
    URL https://codeload.github.com/freetype/freetype/tar.gz/refs/tags/VER-2-14-3
    URL_HASH SHA256=dc49de6b01a266eef4876a4dd34d9842c475d3e28ff2eff63bd2fb760ab56261
    OVERRIDE_FIND_PACKAGE)
FetchContent_MakeAvailable(freetype)
add_library(Freetype::Freetype ALIAS freetype)

if(RMLUI_SOURCE_DIR)
    add_subdirectory("${RMLUI_SOURCE_DIR}" rmlui)
else()
    FetchContent_Declare(rmlui
        GIT_REPOSITORY https://github.com/mikke89/RmlUi.git
        GIT_TAG ba95ffe8bfb6370efb2cdcca927eaad4710c5413)
    FetchContent_MakeAvailable(rmlui)
endif()

add_library(rw_rmlui SHARED RmlBridge.cpp)
target_compile_features(rw_rmlui PRIVATE cxx_std_17)
target_link_libraries(rw_rmlui PRIVATE RmlUi::Core)
if(APPLE)
    target_link_options(rw_rmlui PRIVATE -Wl,-dead_strip -Wl,-x)
elseif(NOT MSVC)
    # JNI 入口位于 .dynsym，-s 只移除静态符号表与调试段。
    target_link_options(rw_rmlui PRIVATE -Wl,--gc-sections -s)
endif()
if(UNIX AND NOT APPLE AND NOT ANDROID)
    target_link_options(rw_rmlui PRIVATE -static-libgcc -static-libstdc++)
endif()
if(NOT ANDROID)
    # JNI 只需要 JVM 头文件；无头运行不依赖 AWT。
    find_package(JNI REQUIRED COMPONENTS JVM)
    target_include_directories(rw_rmlui PRIVATE ${JNI_INCLUDE_DIRS})
endif()
set_target_properties(rw_rmlui PROPERTIES CXX_VISIBILITY_PRESET hidden VISIBILITY_INLINES_HIDDEN ON)
