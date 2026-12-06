#pragma once
#include "PokedexCaptureSession.hpp"
namespace brum { namespace pokedex {
class PokemonGen5Adapter final : public IPokemonGameAdapter {
public:
    explicit PokemonGen5Adapter(PokemonGameIdentity game) : game_(std::move(game)) {}
    PokemonSnapshot inspectSave(PokedexMemoryView) const override;
private:
    PokemonGameIdentity game_;
};
}}
