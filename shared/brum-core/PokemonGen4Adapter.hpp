#pragma once
#include "PokedexCaptureSession.hpp"
namespace brum { namespace pokedex {
class PokemonGen4Adapter final : public IPokemonGameAdapter {
public:
    explicit PokemonGen4Adapter(PokemonGameIdentity game) : game_(std::move(game)) {}
    PokemonSnapshot inspectSave(PokedexMemoryView) const override;
private:
    PokemonGameIdentity game_;
};
}}
