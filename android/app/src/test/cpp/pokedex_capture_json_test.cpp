#include "PokedexCaptureJson.hpp"
#include <cassert>
#include <iostream>

struct CaptureFixture {
    int nationalDexNumber = 809;
    bool isShiny = true;
    std::string metLocationName = "Route \"A\"\\B\n\t";
    std::string storageSource = "save_diff";
    std::string gameCode = "fixture";
    int romRevision = 1;
};

int main() {
    assert(brum::pokedexJsonString(std::string(1, '\0')) == "\"\\u0000\"");
    assert(brum::pokedexJsonString("a\"\\b") == "\"a\\\"\\\\b\"");
    std::cout << brum::pokedexCaptureJson(CaptureFixture{}, "Synthetic Gen7") << '\n';
}
