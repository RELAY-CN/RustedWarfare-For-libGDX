cmake_minimum_required(VERSION 3.24)
project(librocket_dependencies LANGUAGES C)
if(WIN32 AND NOT CMAKE_SIZEOF_VOID_P EQUAL 8)
    message(FATAL_ERROR "libRocket FreeType requires an x64 MSVC environment")
endif()
set(CMAKE_MSVC_RUNTIME_LIBRARY "MultiThreaded$<$<CONFIG:Debug>:Debug>")

include(FetchContent)
# 复用 FreeType 稳定共享 ABI，关闭额外依赖并在 Windows 静态链接运行库。
if(ANDROID OR RW_MOBILE_ROCKET)
    enable_language(CXX)
    set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
    set(CMAKE_POSITION_INDEPENDENT_CODE ON)
else()
    set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
endif()
set(FT_DISABLE_ZLIB ON CACHE BOOL "" FORCE)
set(FT_DISABLE_BZIP2 ON CACHE BOOL "" FORCE)
set(FT_DISABLE_PNG ON CACHE BOOL "" FORCE)
set(FT_DISABLE_HARFBUZZ ON CACHE BOOL "" FORCE)
set(FT_DISABLE_BROTLI ON CACHE BOOL "" FORCE)
FetchContent_Declare(freetype
    URL https://codeload.github.com/freetype/freetype/tar.gz/refs/tags/VER-2-14-3
    URL_HASH SHA256=dc49de6b01a266eef4876a4dd34d9842c475d3e28ff2eff63bd2fb760ab56261)
FetchContent_MakeAvailable(freetype)

if(ANDROID OR RW_MOBILE_ROCKET)
    # 上游构建脚本需要旧版 FindFreetype 和 CMake 测试模块。复用它的正式源码清单。
    FetchContent_Declare(librocket
        URL https://codeload.github.com/libRocket/libRocket/tar.gz/c4384c71f63dc6d1ee3c9726daa637c158b0c3e0
        URL_HASH SHA256=ce7f48161338c5945d4b8cef8cd8aa30b2fccb7b4a33635b71b2fcdd52b028ff)
    FetchContent_MakeAvailable(librocket)

    # 只替换本次构建中的编译单元，四个 ABI 可并行复用同一份只读上游源码。
    function(fix_font_source unit anchor replacement)
        set(directory "${librocket_SOURCE_DIR}/Source/Core/FreeType")
        set(original "${directory}/${unit}.cpp")
        set(patched "${CMAKE_CURRENT_BINARY_DIR}/${unit}.cpp")
        set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${original}")
        file(READ "${original}" source)
        string(REPLACE "${anchor}" "${replacement}" fixed "${source}")
        if(fixed STREQUAL source OR NOT original IN_LIST Core_SRC_FILES)
            message(FATAL_ERROR "Check libRocket FreeType lifetime changes in ${unit}.cpp")
        endif()
        file(GENERATE OUTPUT "${patched}" CONTENT "${fixed}")
        set_source_files_properties("${patched}" PROPERTIES INCLUDE_DIRECTORIES "${directory}")
        list(REMOVE_ITEM Core_SRC_FILES "${original}")
        list(APPEND Core_SRC_FILES "${patched}")
        set(Core_SRC_FILES "${Core_SRC_FILES}" PARENT_SCOPE)
    endfunction()

    function(add_rocket)
        set(PROJECT_SOURCE_DIR "${librocket_SOURCE_DIR}")
        include("${librocket_SOURCE_DIR}/Build/cmake/FileList.cmake")
        # FreeType 和 BitmapFont 共享全局表，二次建文档前必须像 BitmapFont 一样摘除旧实例。
        fix_font_source(FontProvider "delete instance;" "FontDatabase::RemoveFontProvider(instance);\n        delete instance;")
        # 每次新增汉字都可能生成一种字符集。只回收缓存独占的旧句柄，保留页面仍在使用的字形与纹理。
        fix_font_source(FontFace "FontFaceHandle* handle = new FontFaceHandle();" [=[if (iterator != handles.end()) {
        auto& cached = iterator->second;
        for (auto it = cached.begin(); it != cached.end();) {
            if ((*it)->GetReferenceCount() == 1) {
                (*it)->RemoveReference();
                it = cached.erase(it);
            } else {
                ++it;
            }
        }
    }
    FontFaceHandle* handle = new FontFaceHandle();]=])
        add_library(rocket_mobile STATIC ${Core_SRC_FILES} ${Controls_SRC_FILES})
        # 上游 Dictionary 使用 C++17 已移除的 register，桥接代码仍单独使用 C++17。
        set_target_properties(rocket_mobile PROPERTIES CXX_STANDARD 14 CXX_STANDARD_REQUIRED ON)
        target_include_directories(rocket_mobile PUBLIC "${librocket_SOURCE_DIR}/Include")
        target_compile_definitions(rocket_mobile PUBLIC ROCKET_STATIC_LIB)
        target_link_libraries(rocket_mobile PRIVATE freetype)
    endfunction()
    add_rocket()
    set(bridge "${CMAKE_CURRENT_SOURCE_DIR}/../../../RmlUi/Native/RmlBridge.cpp")
    # 本地化的 MSVC /showIncludes 输出可能让 Ninja 漏记跨目录桥接头文件。
    set_property(SOURCE "${bridge}" APPEND PROPERTY OBJECT_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/RocketMobile.h")
    add_library(rw_librocket SHARED "${bridge}")
    target_compile_features(rw_librocket PRIVATE cxx_std_17)
    target_compile_definitions(rw_librocket PRIVATE RW_LIBROCKET)
    target_include_directories(rw_librocket PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}")
    target_link_libraries(rw_librocket PRIVATE rocket_mobile)
    if(ANDROID)
        target_link_options(rw_librocket PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL -s)
    else()
        find_package(JNI REQUIRED COMPONENTS JVM)
        target_include_directories(rw_librocket PRIVATE ${JNI_INCLUDE_DIRS})
    endif()
    if(MSVC)
        target_compile_options(rw_librocket PRIVATE /utf-8)
    endif()
endif()
