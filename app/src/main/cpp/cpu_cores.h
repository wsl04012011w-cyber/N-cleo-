#pragma once

#include <algorithm>
#include <cstdlib>
#include <istream>
#include <iterator>
#include <string>
#include <vector>

// Núcleos de eficiência (Cortex-A53/A35/A55/A510/A520) listados em /proc/cpuinfo. O clock sozinho engana:
// no Helio G99 e no Dimensity 6100+ os A55 chegam a 91% do clock dos A76.
inline std::vector<int> little_core_ids(std::istream & cpuinfo) {
    static const char * const kLittleParts[] = {"0xd03", "0xd04", "0xd05", "0xd46", "0xd80"};
    std::vector<int> ids;
    std::string line;
    int cpu = -1;
    while (std::getline(cpuinfo, line)) {
        const size_t colon = line.find(':');
        if (colon == std::string::npos) continue;
        if (line.rfind("processor", 0) == 0) {
            cpu = std::atoi(line.c_str() + colon + 1);
        } else if (line.rfind("CPU part", 0) == 0 && cpu >= 0 &&
                   std::any_of(std::begin(kLittleParts), std::end(kLittleParts), [&](const char * part) {
                       return line.find(part, colon) != std::string::npos;
                   })) {
            ids.push_back(cpu);
        }
    }
    return ids;
}
