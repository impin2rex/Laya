cmake_minimum_required(VERSION 3.16)

project(laya_window LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

foreach(suffix "" _DEBUG _RELEASE _RELWITHDEBINFO _MINSIZEREL)
    set(CMAKE_LIBRARY_OUTPUT_DIRECTORY${suffix} ${CMAKE_BINARY_DIR})
    set(CMAKE_RUNTIME_OUTPUT_DIRECTORY${suffix} ${CMAKE_BINARY_DIR})
endforeach()

add_library(laya_window SHARED window_jni.cpp)
set_target_properties(laya_window PROPERTIES PREFIX "")

if(DEFINED ENV{JAVA_HOME})
    target_include_directories(laya_window PRIVATE
        $ENV{JAVA_HOME}/include
        $ENV{JAVA_HOME}/include/win32
    )
else()
    find_package(JNI REQUIRED)
    target_include_directories(laya_window PRIVATE ${JNI_INCLUDE_DIRS})
endif()

# Cross-building for Windows: the host JDK has no Windows `jni_md.h`. Same
# fallback as the analyser — see ../CMakeLists.txt. After the JDK's own paths,
# so a real Windows JDK always wins.
if(CMAKE_SYSTEM_NAME STREQUAL "Windows" AND NOT CMAKE_HOST_WIN32)
    target_include_directories(laya_window PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/../win32)
endif()

target_link_libraries(laya_window PRIVATE user32 dwmapi ole32 uuid)

if(MINGW)
    # The desktop app loads this DLL from its private runtime directory. Gradle daemons and
    # installed builds do not inherit the developer toolchain's bin directory, so leaving MinGW's
    # libwinpthread dynamic makes the bridge silently unavailable even though the DLL itself was
    # packaged correctly.
    target_link_options(laya_window PRIVATE -static -static-libgcc -static-libstdc++)
endif()

# Music recognition's result notification (native/notify/laya_notify_win.cpp): a native, silent Windows
# notification with Try again; plain C API, loaded through JNA.
add_library(laya_notify SHARED ../notify/laya_notify_win.cpp)
set_target_properties(laya_notify PROPERTIES PREFIX "")
target_link_libraries(laya_notify PRIVATE ole32 shell32 shlwapi propsys uuid runtimeobject)
if(MINGW)
    target_link_options(laya_notify PRIVATE -static -static-libgcc -static-libstdc++)
endif()

# An independent bridge, so the window frame never depends on WebView2.
if(WEBVIEW2_INCLUDE_DIR)
    add_library(laya_webview2 SHARED webview2.cpp)
    set_target_properties(laya_webview2 PROPERTIES PREFIX "")
    target_include_directories(laya_webview2 PRIVATE "${WEBVIEW2_INCLUDE_DIR}")
    target_link_libraries(laya_webview2 PRIVATE user32 ole32 uuid)
    if(MINGW)
        target_link_options(laya_webview2 PRIVATE -static -static-libgcc -static-libstdc++)
        if(NOT CMAKE_HOST_WIN32)
            # The SDK spells this EventToken.h. MinGW installs it in lower case.
            file(WRITE "${CMAKE_CURRENT_BINARY_DIR}/EventToken.h" "#include <eventtoken.h>\n")
            target_include_directories(laya_webview2 PRIVATE "${CMAKE_CURRENT_BINARY_DIR}")
        endif()
    endif()
endif()
