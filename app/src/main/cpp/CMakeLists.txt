cmake_minimum_required(VERSION 3.31.6)

project("androaiagent_llama" VERSION 2.0.0 LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(PROJECT_ROOT "${CMAKE_CURRENT_LIST_DIR}/../../../..")
get_filename_component(PROJECT_ROOT_ABS "${PROJECT_ROOT}" ABSOLUTE)
set(CMAKE_C_FLAGS   "${CMAKE_C_FLAGS} -ffile-prefix-map=${PROJECT_ROOT_ABS}=."   CACHE STRING "" FORCE)
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -ffile-prefix-map=${PROJECT_ROOT_ABS}=." CACHE STRING "" FORCE)
add_compile_options("-ffile-prefix-map=${PROJECT_ROOT_ABS}=.")

if(DEFINED ANDROID_ABI)
    message(STATUS "AndroAIAgent: Building native llama.cpp for ABI=${ANDROID_ABI}")
    if(ANDROID_ABI STREQUAL "arm64-v8a")
        set(GGML_SYSTEM_ARCH "ARM" CACHE STRING "" FORCE)
        set(GGML_CPU_KLEIDIAI ON CACHE BOOL "" FORCE)
        set(GGML_OPENMP ON CACHE BOOL "" FORCE)
    elseif(ANDROID_ABI STREQUAL "x86_64")
        set(GGML_SYSTEM_ARCH "x86" CACHE STRING "" FORCE)
        set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
        set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
    else()
        message(FATAL_ERROR "Unsupported ABI: ${ANDROID_ABI}")
    endif()
endif()

set(LLAMA_SRC "${CMAKE_CURRENT_LIST_DIR}/../../../../third_party/llama.cpp")
add_subdirectory("${LLAMA_SRC}" build-llama)

add_library(androaiagent_llama SHARED
    androaiagent_llama_jni.cpp
)

target_compile_options(androaiagent_llama PRIVATE -O3 -fvisibility=hidden)

target_compile_definitions(androaiagent_llama PRIVATE
    GGML_SYSTEM_ARCH=${GGML_SYSTEM_ARCH}
    GGML_CPU_KLEIDIAI=$<BOOL:${GGML_CPU_KLEIDIAI}>
    GGML_OPENMP=$<BOOL:${GGML_OPENMP}>
)

target_include_directories(androaiagent_llama PRIVATE
    "${LLAMA_SRC}"
    "${LLAMA_SRC}/common"
    "${LLAMA_SRC}/include"
    "${LLAMA_SRC}/ggml/include"
    "${LLAMA_SRC}/ggml/src"
)

target_link_libraries(androaiagent_llama
    llama
    llama-common
    android
    log
)
