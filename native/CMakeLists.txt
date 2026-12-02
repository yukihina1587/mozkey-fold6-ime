cmake_minimum_required(VERSION 3.22)
project(foldzenz LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
foreach(option LLAMA_BUILD_COMMON LLAMA_BUILD_TESTS LLAMA_BUILD_TOOLS LLAMA_BUILD_EXAMPLES
               LLAMA_BUILD_SERVER LLAMA_BUILD_APP LLAMA_OPENSSL GGML_NATIVE GGML_OPENMP)
  set(${option} OFF CACHE BOOL "" FORCE)
endforeach()
add_subdirectory("${LLAMA_DIR}" llama EXCLUDE_FROM_ALL)
add_library(foldzenz SHARED inference.cpp)
target_link_libraries(foldzenz PRIVATE llama log android)
target_link_options(foldzenz PRIVATE "-Wl,-z,max-page-size=16384")
