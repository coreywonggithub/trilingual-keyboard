# librime uses classic FindBoost variables, while the official Boost 1.89 CMake superproject exports
# modern targets and modular include paths. Bridge those APIs without searching host libraries.
if(NOT TARGET Boost::regex)
  message(FATAL_ERROR "The official Boost CMake targets must be loaded before finding Boost")
endif()

set(Boost_FOUND TRUE)
set(Boost_VERSION_STRING "1.89.0")
set(Boost_VERSION 108900)
set(Boost_INCLUDE_DIRS "")
set(Boost_LIBRARY_DIRS "")
set(Boost_LIBRARIES
    Boost::algorithm
    Boost::crc
    Boost::dll
    Boost::interprocess
    Boost::range
    Boost::regex
    Boost::scope_exit
    Boost::signals2
    Boost::utility
    Boost::uuid)
