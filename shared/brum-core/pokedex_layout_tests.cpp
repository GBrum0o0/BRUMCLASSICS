#include "PokemonPlatinumAdapter.hpp"
#include <iostream>
int main() {
    brum::pokedex::PlatinumRamLayout l;
    const auto end = l.boxStorageOffset + l.boxCount * l.boxSlots * 136u;
    if (l.boxStorageOffset != 0u && l.boxStorageOffset < l.partyArrayOffset + 6u * 236u && end > l.partyCountOffset) {
        std::cerr << "FAIL: default Platinum box scan overlaps party RAM\n"; return 1;
    }
    std::cout << "Platinum layout safety PASS\n";
}
