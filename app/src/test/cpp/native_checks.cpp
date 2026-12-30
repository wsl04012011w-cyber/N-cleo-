// g++ -std=c++17 -I app/src/main/cpp app/src/test/cpp/native_checks.cpp -o /tmp/native_checks && /tmp/native_checks
#undef NDEBUG
#include <cassert>
#include <sstream>

#include "cpu_cores.h"

static std::vector<int> littles(const std::vector<std::string> & parts) {
    std::ostringstream info;
    for (size_t i = 0; i < parts.size(); ++i) {
        info << "processor\t: " << i << "\nBogoMIPS\t: 26.00\nCPU implementer\t: 0x41\nCPU part\t: " << parts[i] << "\n\n";
    }
    std::istringstream in(info.str());
    return little_core_ids(in);
}

int main() {
    const std::string a55 = "0xd05", a76 = "0xd0b", a78 = "0xd41";
    assert((littles({a55, a55, a55, a55, a55, a55, a76, a76}) == std::vector<int>{0, 1, 2, 3, 4, 5})); // Galaxy A15
    assert((littles({a55, a55, a55, a55, a78, a78, a78, a78}) == std::vector<int>{0, 1, 2, 3}));       // Galaxy A36
    assert(littles({"0x804"}).empty());
}
