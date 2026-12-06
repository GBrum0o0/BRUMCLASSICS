#pragma once
#include "PokedexCaptureSession.hpp"
namespace brum { namespace pokedex {
class PokemonGen3Adapter final : public IPokemonGameAdapter {
public:
    explicit PokemonGen3Adapter(PokemonGameIdentity game) : game_(std::move(game)) {}
    PokemonSnapshot inspectSave(PokedexMemoryView) const override;
    PokemonSnapshot inspectRam(const PokedexHostContext&) const override;
private:
    PokemonGameIdentity game_;
};
}}
