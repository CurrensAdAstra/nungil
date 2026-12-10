cmake_minimum_required(VERSION 3.22.1)
project(nungil_native C CXX)

# ── 안경 마이크 LC3 디코더(google/liblc3, Apache-2.0) ──
file(GLOB LC3_SRC ${CMAKE_CURRENT_SOURCE_DIR}/liblc3/src/*.c)
add_library(nungil_lc3 SHARED lc3_jni.c ${LC3_SRC})
target_include_directories(nungil_lc3 PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/liblc3/include)
target_compile_options(nungil_lc3 PRIVATE -O2 -ffast-math -Wno-unused-parameter)
target_link_libraries(nungil_lc3 m)

# ── 폰 안 LLM(llama.cpp, MIT) ──
# 소스는 llama/llama.cpp-<태그>.tar.xz 한 파일(CPU 백엔드만 골라 묶음, llama/VENDORED.md).
# 빌드 폴더에 풀어서 쓰므로 빌드할 때 인터넷이 필요 없다.
# 이 부분의 빌드가 막히면 build.gradle의 cmake arguments에 "-DNUNGIL_LLM=OFF"를 넣어 빼고 빌드할 수 있다(앱은 폰 안 LLM 없이 돈다)
option(NUNGIL_LLM "build the on-device LLM (llama.cpp)" ON)
if(NOT NUNGIL_LLM)
    return()
endif()
set(LLAMA_TAG b13151)
set(LLAMA_TAR ${CMAKE_CURRENT_SOURCE_DIR}/llama/llama.cpp-${LLAMA_TAG}.tar.xz)
set(LLAMA_TAR_SHA256 db3eecdad7ddc170aa6651b9943b738f0a97295c17bc05a3b2ec48ef8ffcb9ef)
set(LLAMA_ROOT ${CMAKE_CURRENT_BINARY_DIR}/llama-src-${LLAMA_TAG})
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS ${LLAMA_TAR})
if(NOT EXISTS ${LLAMA_ROOT}/llama.cpp/NUNGIL_TAG)
    file(SHA256 ${LLAMA_TAR} LLAMA_TAR_GOT)
    if(NOT LLAMA_TAR_GOT STREQUAL LLAMA_TAR_SHA256)
        message(FATAL_ERROR "llama.cpp source archive SHA-256 mismatch: ${LLAMA_TAR_GOT}")
    endif()
    file(REMOVE_RECURSE ${LLAMA_ROOT})
    file(ARCHIVE_EXTRACT INPUT ${LLAMA_TAR} DESTINATION ${LLAMA_ROOT})
endif()

# 정적 라이브러리로 만들어 libnungil_llm.so 하나에 넣는다. CPU 백엔드만, 빌드 때 네트워크·OpenSSL 없이
set(BUILD_SHARED_LIBS OFF)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
foreach(opt LLAMA_BUILD_COMMON LLAMA_BUILD_TESTS LLAMA_BUILD_TOOLS LLAMA_BUILD_EXAMPLES LLAMA_BUILD_SERVER LLAMA_BUILD_APP
            LLAMA_OPENSSL GGML_NATIVE GGML_OPENMP GGML_LLAMAFILE GGML_CCACHE GGML_BACKEND_DL GGML_CPU_ALL_VARIANTS)
    set(${opt} OFF CACHE BOOL "" FORCE)
endforeach()
if(ANDROID_ABI STREQUAL "arm64-v8a")
    # 갤럭시 S24 세대(Cortex-X4·A720·A520)가 가진 dotprod·fp16·i8mm을 쓴다.
    # 이 기능이 없는 폰에서는 앱이 이 라이브러리를 열지 않는다(LocalLlm.supported)
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16+i8mm" CACHE STRING "" FORCE)
endif()

# 디버그 빌드에서도 최적화한다(-O0이면 몇십 배 느려 쓸 수가 없다). 디버그 정보는 빼서 빌드 크기를 줄인다.
# 여기서부터 만드는 대상(llama.cpp 전부와 nungil_llm)에만 붙는다
add_compile_options(-O3 -DNDEBUG -g0)
add_subdirectory(${LLAMA_ROOT}/llama.cpp ${CMAKE_CURRENT_BINARY_DIR}/llama-build EXCLUDE_FROM_ALL)

add_library(nungil_llm SHARED llm_jni.cpp)
target_compile_features(nungil_llm PRIVATE cxx_std_17)
target_link_libraries(nungil_llm PRIVATE llama)
if(ANDROID)
    target_link_libraries(nungil_llm PRIVATE log)
endif()
