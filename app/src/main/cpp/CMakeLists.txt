cmake_minimum_required(VERSION 3.22.1)
project(mz_local_model LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
# Instrumentation runs the CPU model in a debug APK. Keep native arithmetic
# optimized there as in release while retaining debug symbols and assertions.
# Otherwise the emulator measures unoptimized inference rather than runtime behavior.
add_compile_options($<$<CONFIG:Debug>:-O3>)
include(FetchContent)
FetchContent_Declare(llama_cpp
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG ec428b02c347767f24c78111309e3f30d2ada289)
FetchContent_MakeAvailable(llama_cpp)
add_library(mz_local_model SHARED model.cpp)
target_link_libraries(mz_local_model PRIVATE llama android log)
target_link_options(mz_local_model PRIVATE "-Wl,-z,max-page-size=16384")
