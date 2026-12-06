#pragma once
#include "PokedexCaptureSession.hpp"
namespace brum { namespace pokedex {
class PokemonGen2Adapter final : public IPokemonGameAdapter {
public:
    explicit PokemonGen2Adapter(PokemonGameIdentity game) : game_(std::move(game)) {}
    PokemonSnapshot inspectSave(PokedexMemoryView) const override;
    PokemonSnapshot inspectRam(const PokedexHostContext&) const override;
private:
    PokemonGameIdentity game_;
};
}}
