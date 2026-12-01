cmake_minimum_required(VERSION 3.24)
project(rw_rmlui LANGUAGES C CXX)

include(FetchContent)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(RMLUI_SAMPLES OFF CACHE BOOL "" FORCE)
set(RMLUI_TESTS OFF CACHE BOOL "" FORCE)
set(BUILD_TESTING OFF CACHE BOOL "" FORCE)
set(RMLUI_LUA_BINDINGS OFF CACHE BOOL "" FORCE)
set(RMLUI_LOTTIE_PLUGIN OFF CACHE BOOL "" FORCE)
set(RMLUI_SVG_PLUGIN OFF CACHE BOOL "" FORCE)
set(RMLUI_FONT_ENGINE freetype CACHE STRING "" FORCE)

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
if(NOT ANDROID)
    # JNI 只需要 JVM 头文件；无头运行不依赖 AWT。
    find_package(JNI REQUIRED COMPONENTS JVM)
    target_include_directories(rw_rmlui PRIVATE ${JNI_INCLUDE_DIRS})
endif()
set_target_properties(rw_rmlui PROPERTIES CXX_VISIBILITY_PRESET hidden VISIBILITY_INLINES_HIDDEN ON)
