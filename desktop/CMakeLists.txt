# Fylz for Ubuntu Touch, Linux, Windows and macOS: one Qt Quick shell over the Rust core.
# Qt 5.15 (Ubuntu Touch) and Qt 6 build from the same sources; -DFYLZ_QT=5 picks the older one.
cmake_minimum_required(VERSION 3.16)
project(fylz VERSION 0.2.0 LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_AUTOMOC ON)
set(CMAKE_AUTORCC ON)
if(NOT CMAKE_BUILD_TYPE AND NOT CMAKE_CONFIGURATION_TYPES)
    set(CMAKE_BUILD_TYPE Release)
endif()

set(FYLZ_QT 6 CACHE STRING "Major version of Qt to build with (5 or 6)")
option(FYLZ_TESTS "Build the test that drives the real window" OFF)
option(FYLZ_CLICK "Lay the install out as an Ubuntu Touch click package" OFF)
set(FYLZ_RUST_TARGET "" CACHE STRING "Rust target triple when cross-compiling")
set(FYLZ_CORE_LIBRARY "" CACHE FILEPATH "A core library that is built already; empty to build it")

set(components Core Gui Qml Quick Concurrent)
if(FYLZ_TESTS)
    list(APPEND components Test)
endif()
find_package(Qt${FYLZ_QT} REQUIRED COMPONENTS ${components})
# PDF pages need Qt 6's own reader. Without it a PDF opens in the system's viewer.
if(FYLZ_QT EQUAL 6)
    find_package(Qt6 QUIET OPTIONAL_COMPONENTS Pdf)
endif()
find_package(Threads REQUIRED)

# --- the Rust core -------------------------------------------------------------------------------
set(core_dir "${CMAKE_CURRENT_SOURCE_DIR}/../core")
add_library(fylz_core STATIC IMPORTED GLOBAL)
if(FYLZ_CORE_LIBRARY)
    set(core_library "${FYLZ_CORE_LIBRARY}")
else()
    set(core_target_dir "${CMAKE_CURRENT_BINARY_DIR}/core")
    set(core_args build --release --locked --manifest-path "${core_dir}/Cargo.toml"
        --package fylz-ffi-c --target-dir "${core_target_dir}")
    set(core_run_dir "${core_dir}") # where rust-toolchain.toml picks the compiler
    set(core_out "${core_target_dir}")
    if(FYLZ_RUST_TARGET)
        list(APPEND core_args --target ${FYLZ_RUST_TARGET})
        # A cross-compiling container brings a compiler with the target set up: use that one, with a
        # place of its own for downloads, since the container's is read-only.
        set(core_run_dir "${CMAKE_CURRENT_BINARY_DIR}")
        set(core_env ${CMAKE_COMMAND} -E env "CARGO_HOME=${CMAKE_CURRENT_BINARY_DIR}/cargo")
        string(APPEND core_out "/${FYLZ_RUST_TARGET}")
    endif()
    if(MSVC)
        set(core_library "${core_out}/release/fylz_ffi_c.lib")
    else()
        set(core_library "${core_out}/release/libfylz_ffi_c.a")
    endif()
    find_program(CARGO cargo HINTS "$ENV{CARGO_HOME}/bin" "$ENV{HOME}/.cargo/bin" REQUIRED)
    # Cargo knows best whether anything changed, so it is asked every time.
    add_custom_target(fylz_core_build
        COMMAND ${core_env} ${CARGO} ${core_args}
        WORKING_DIRECTORY "${core_run_dir}"
        BYPRODUCTS "${core_library}"
        COMMENT "Building the Rust core"
        VERBATIM USES_TERMINAL)
    add_dependencies(fylz_core fylz_core_build)
endif()
set_target_properties(fylz_core PROPERTIES IMPORTED_LOCATION "${core_library}")
target_include_directories(fylz_core INTERFACE "${core_dir}/crates/fylz-ffi-c/include")
if(WIN32)
    set(core_system_libraries bcrypt advapi32 user32 userenv ws2_32 ntdll dbghelp)
elseif(APPLE)
    set(core_system_libraries "-framework CoreFoundation" iconv)
else()
    set(core_system_libraries crypto dl m)
endif()

# --- the app -------------------------------------------------------------------------------------
add_library(fylz_shell STATIC
    src/app.cpp src/app.h
    src/core.cpp src/core.h
    src/foldermodel.cpp src/foldermodel.h
    src/glyph.cpp src/glyph.h
    src/jobs.cpp src/jobs.h
    src/thumbnails.cpp src/thumbnails.h
    src/shell.cpp src/shell.h)
target_include_directories(fylz_shell PUBLIC src)
target_compile_definitions(fylz_shell PUBLIC FYLZ_VERSION="${PROJECT_VERSION}")
target_link_libraries(fylz_shell PUBLIC
    Qt${FYLZ_QT}::Core Qt${FYLZ_QT}::Gui Qt${FYLZ_QT}::Qml Qt${FYLZ_QT}::Quick Qt${FYLZ_QT}::Concurrent
    fylz_core ${core_system_libraries} Threads::Threads)
if(TARGET Qt6::Pdf)
    message(STATUS "PDF pages: Qt Pdf")
    target_link_libraries(fylz_shell PUBLIC Qt6::Pdf)
    target_compile_definitions(fylz_shell PUBLIC FYLZ_HAS_PDF)
else()
    message(STATUS "PDF pages: none, the system viewer opens them")
endif()
if(MSVC)
    target_compile_options(fylz_shell PUBLIC /W4 /utf-8 /permissive- /Zc:__cplusplus)
else()
    target_compile_options(fylz_shell PRIVATE -Wall -Wextra)
endif()
if(NOT FYLZ_CORE_LIBRARY)
    add_dependencies(fylz_shell fylz_core_build)
endif()

set(app_sources src/main.cpp qml/fylz.qrc)
if(WIN32)
    list(APPEND app_sources icons/fylz.rc)
elseif(APPLE)
    list(APPEND app_sources icons/fylz.icns)
    set_source_files_properties(icons/fylz.icns PROPERTIES MACOSX_PACKAGE_LOCATION Resources)
endif()
add_executable(fylz ${app_sources})
target_link_libraries(fylz PRIVATE fylz_shell)
target_include_directories(fylz PRIVATE icons) # where fylz.rc finds its picture
set_target_properties(fylz PROPERTIES
    WIN32_EXECUTABLE ON
    MACOSX_BUNDLE ON
    MACOSX_BUNDLE_INFO_PLIST "${CMAKE_CURRENT_SOURCE_DIR}/macos/Info.plist.in")

if(APPLE)
    set_target_properties(fylz PROPERTIES OUTPUT_NAME Fylz)
endif()

if(FYLZ_CLICK)
    install(TARGETS fylz RUNTIME DESTINATION .)
    foreach(file manifest.json fylz.apparmor)
        configure_file("../ut/${file}.in" "${file}" @ONLY)
        install(FILES "${CMAKE_CURRENT_BINARY_DIR}/${file}" DESTINATION .)
    endforeach()
    install(FILES ../ut/fylz.desktop ../LICENSE ../THIRD_PARTY_NOTICES.md DESTINATION .)
    install(FILES icons/fylz.png DESTINATION .)
elseif(NOT WIN32 AND NOT APPLE)
    include(GNUInstallDirs)
    install(TARGETS fylz RUNTIME DESTINATION ${CMAKE_INSTALL_BINDIR})
    install(FILES ../linux/io.github.mbaliga.Fylz.desktop DESTINATION ${CMAKE_INSTALL_DATADIR}/applications)
    install(FILES ../linux/io.github.mbaliga.Fylz.metainfo.xml DESTINATION ${CMAKE_INSTALL_DATADIR}/metainfo)
    install(FILES icons/fylz.png DESTINATION ${CMAKE_INSTALL_DATADIR}/icons/hicolor/512x512/apps
        RENAME io.github.mbaliga.Fylz.png)
endif()

if(FYLZ_TESTS)
    enable_testing()
    add_executable(fylz_window_test tests/window_test.cpp qml/fylz.qrc)
    target_link_libraries(fylz_window_test PRIVATE fylz_shell Qt${FYLZ_QT}::Test)
    set_target_properties(fylz_window_test PROPERTIES WIN32_EXECUTABLE OFF MACOSX_BUNDLE OFF)
    add_test(NAME window COMMAND fylz_window_test)
endif()
