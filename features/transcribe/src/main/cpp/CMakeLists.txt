cmake_minimum_required(VERSION 3.22)
project(hedtext LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)

include(FetchContent)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
if(ANDROID)
  set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
  set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
  if(ANDROID_ABI STREQUAL "arm64-v8a")
    # One library for each generation of processors, and the phone loads the best one it can run. The names are also in EngineService.
    set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
    set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
  endif()
else()
  set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
endif()
FetchContent_Declare(whisper
  GIT_REPOSITORY https://github.com/ggml-org/whisper.cpp.git
  GIT_TAG 96ec4d9823e9d0211944172da35f9f29134af990 # v1.9.6
  GIT_SHALLOW FALSE)
if(ANDROID)
  # The errors of the library name their source file. Without this, the folders of whoever built the app would be inside it.
  set(WHISPER_FROM "${FETCHCONTENT_BASE_DIR}/whisper-src")
  if(FETCHCONTENT_SOURCE_DIR_WHISPER)
    set(WHISPER_FROM "${FETCHCONTENT_SOURCE_DIR_WHISPER}")
  endif()
  add_compile_options("-ffile-prefix-map=${WHISPER_FROM}=whisper.cpp" "-ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=hedtext")
  # The linker makes its build id from the library as it is before the debug information is taken out, and that names the folders of the build.
  # Without one, two builds of the same code are the same bytes, which F-Droid checks before it ships our APK.
  add_link_options("LINKER:--build-id=none")
endif()
FetchContent_MakeAvailable(whisper)

if(ANDROID)
  add_library(hedtext SHARED engine.cpp jni.cpp)
  target_link_libraries(hedtext PRIVATE whisper ggml log)
else()
  add_executable(hedtool engine.cpp tool.cpp)
  target_link_libraries(hedtool PRIVATE whisper)
endif()
