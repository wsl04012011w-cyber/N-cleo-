cmake_minimum_required(VERSION 3.22.1)
project(nucleo_llama LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Caminho do repositório llama.cpp (passado pelo Gradle/CI via -DLLAMA_CPP_DIR=...)
if(NOT DEFINED LLAMA_CPP_DIR)
    set(LLAMA_CPP_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../../third_party/llama.cpp")
endif()

if(NOT EXISTS "${LLAMA_CPP_DIR}/CMakeLists.txt")
    message(FATAL_ERROR "llama.cpp não encontrado em: ${LLAMA_CPP_DIR}")
endif()

option(NUCLEO_ENABLE_VULKAN "Habilitar backend Vulkan no ggml/llama.cpp" OFF)
option(NUCLEO_ENABLE_MTMD "Compilar suporte multimodal (libmtmd) para imagens" ON)

# ==============================================================================
# Configurações e otimizações recomendadas pelo llama.cpp para Android (arm64)
# ==============================================================================
# Garante otimização -O3 -DNDEBUG para ggml/llama mesmo quando o Gradle rodar assembleDebug
set(CMAKE_BUILD_TYPE "Release" CACHE STRING "Build type" FORCE)
set(CMAKE_C_FLAGS_DEBUG "-O3 -DNDEBUG" CACHE STRING "" FORCE)
set(CMAKE_CXX_FLAGS_DEBUG "-O3 -DNDEBUG" CACHE STRING "" FORCE)
set(CMAKE_C_FLAGS_RELEASE "-O3 -DNDEBUG" CACHE STRING "" FORCE)
set(CMAKE_CXX_FLAGS_RELEASE "-O3 -DNDEBUG" CACHE STRING "" FORCE)

# 1. Cross-compilation obrigatória: desabilita -march=native do host x86_64
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)

# 2. Threading: desabilita OpenMP para evitar dependência de libomp.so ausente
#    no sistema Android; utiliza o threadpool nativo leve do ggml.
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)

# 3. Arm KleidiAI + ISA alvo armv8.2-a+dotprod+fp16 (Cortex-A78, sem i8mm)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_CPU_KLEIDIAI ON CACHE BOOL "" FORCE)
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
else()
    set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
endif()

# 4. Habilita 'common' (para parser Jinja/minja em chat.h) e desativa backends/binários não usados
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_OPENCL OFF CACHE BOOL "" FORCE)
set(GGML_HEXAGON OFF CACHE BOOL "" FORCE)
set(GGML_CUDA OFF CACHE BOOL "" FORCE)
set(GGML_BLAS OFF CACHE BOOL "" FORCE)
set(GGML_RPC OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON ON CACHE BOOL "" FORCE)
if(NUCLEO_ENABLE_MTMD)
    set(LLAMA_BUILD_MTMD ON CACHE BOOL "" FORCE)
else()
    set(LLAMA_BUILD_MTMD OFF CACHE BOOL "" FORCE)
endif()
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

if(NUCLEO_ENABLE_VULKAN)
    set(GGML_VULKAN ON CACHE BOOL "" FORCE)
    if(ANDROID)
        # Use the Android NDK Vulkan headers/loader, but host glslc and SPIRV-Headers
        # for shader generation during cross-compilation.
        set(Vulkan_INCLUDE_DIR "${CMAKE_SYSROOT}/usr/include" CACHE PATH "" FORCE)
        find_library(NUCLEO_ANDROID_VULKAN_LIBRARY NAMES vulkan REQUIRED)
        set(Vulkan_LIBRARY "${NUCLEO_ANDROID_VULKAN_LIBRARY}" CACHE FILEPATH "" FORCE)
        if(EXISTS "/usr/share/cmake/SPIRV-Headers/SPIRV-HeadersConfig.cmake")
            set(SPIRV-Headers_DIR "/usr/share/cmake/SPIRV-Headers" CACHE PATH "" FORCE)
        endif()
    endif()
else()
    set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
endif()

add_subdirectory("${LLAMA_CPP_DIR}" llama.cpp EXCLUDE_FROM_ALL)

set(NUCLEO_COMMON_TARGET "")
if(TARGET common)
    set(NUCLEO_COMMON_TARGET common)
elseif(TARGET llama-common)
    set(NUCLEO_COMMON_TARGET llama-common)
endif()

set(NUCLEO_MTMD_TARGET "")
if(NUCLEO_ENABLE_MTMD AND TARGET mtmd AND EXISTS "${LLAMA_CPP_DIR}/tools/mtmd/mtmd.h")
    set(NUCLEO_MTMD_TARGET mtmd)
endif()

message(STATUS "[NucleoCMake] CMAKE_BUILD_TYPE=${CMAKE_BUILD_TYPE} | C_FLAGS_DEBUG=${CMAKE_C_FLAGS_DEBUG} | CXX_FLAGS_DEBUG=${CMAKE_CXX_FLAGS_DEBUG} | GGML_CPU_ARM_ARCH=${GGML_CPU_ARM_ARCH} | GGML_CPU_KLEIDIAI=${GGML_CPU_KLEIDIAI} | COMMON=${NUCLEO_COMMON_TARGET} | MTMD=${NUCLEO_MTMD_TARGET}")
if(TARGET ggml-cpu)
    get_target_property(_ggml_cpu_opts ggml-cpu COMPILE_OPTIONS)
    message(STATUS "[NucleoCMake] ggml-cpu COMPILE_OPTIONS=${_ggml_cpu_opts}")
endif()

add_library(nucleo_llama SHARED
    nucleo_llama_jni.cpp
)

if(NUCLEO_COMMON_TARGET AND EXISTS "${LLAMA_CPP_DIR}/common/chat.h")
    target_include_directories(nucleo_llama PRIVATE
        "${LLAMA_CPP_DIR}/common"
        "${LLAMA_CPP_DIR}/vendor"
    )
    target_compile_definitions(nucleo_llama PRIVATE NUCLEO_HAS_LLAMA_COMMON=1)
endif()

if(NUCLEO_MTMD_TARGET)
    target_include_directories(nucleo_llama PRIVATE
        "${LLAMA_CPP_DIR}/tools/mtmd"
    )
    target_compile_definitions(nucleo_llama PRIVATE NUCLEO_HAS_MTMD=1)
endif()

target_compile_options(nucleo_llama PRIVATE
    -O3
    -DNDEBUG
    -fvisibility=hidden
    -ffunction-sections
    -fdata-sections
)

# Alinhamento ELF de 16 KB obrigatório para Android 15+ (NDK r28+) + gc-sections + sem build-id
target_link_options(nucleo_llama PRIVATE
    -Wl,--gc-sections
    -Wl,--build-id=none
    -Wl,-z,max-page-size=16384
)

find_library(LOG_LIB log)
find_library(ANDROID_LIB android)

target_link_libraries(nucleo_llama PRIVATE
    ${NUCLEO_MTMD_TARGET}
    llama
    ${NUCLEO_COMMON_TARGET}
    ggml
    ${ANDROID_LIB}
    ${LOG_LIB}
)
