cmake_minimum_required(VERSION 3.22.1)

project("androaiagent_apex" VERSION 3.0.0 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(APEX_SRC "${CMAKE_CURRENT_LIST_DIR}/../../../../third_party/apex-infer")

set(D9300_ENABLE_VULKAN ON CACHE BOOL "Enable Vulkan 1.3 compute backend" FORCE)
set(D9300_ARM_RUNTIME_DISPATCH ON CACHE BOOL "Enable Play-Store-safe runtime ARM64 ISA dispatch" FORCE)
set(D9300_BUILD_CLI OFF CACHE BOOL "" FORCE)
set(D9300_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(D9300_BUILD_JNI OFF CACHE BOOL "" FORCE)

add_subdirectory("${APEX_SRC}" build-apex)

add_library(androaiagent_apex SHARED
    androaiagent_apex_jni.cpp
)

target_compile_options(androaiagent_apex PRIVATE -O3 -fvisibility=hidden)

target_include_directories(androaiagent_apex PRIVATE
    "${APEX_SRC}/include"
)

target_link_libraries(androaiagent_apex PRIVATE
    d9300_core
    android
    log
)

if(ANDROID)
    # Android 15/16 16-KB ELF page-size alignment
    target_link_options(androaiagent_apex PRIVATE -Wl,-z,max-page-size=16384)
endif()
