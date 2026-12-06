#pragma once
#include "PokedexCaptureSession.hpp"
namespace brum { namespace pokedex {
class PokemonGen67Adapter final : public IPokemonGameAdapter {
public:
    explicit PokemonGen67Adapter(PokemonGameIdentity game) : game_(std::move(game)) {}
    PokemonSnapshot inspectSave(PokedexMemoryView) const override;
private:
    PokemonGameIdentity game_;
};
}}
