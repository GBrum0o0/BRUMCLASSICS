#include "PokemonGen67Adapter.hpp"
namespace brum { namespace pokedex {
using namespace pokemon_detail;
PokemonSnapshot PokemonGen67Adapter::inspectSave(PokedexMemoryView v) const {
    PokemonSnapshot s;
    const uint32_t id=uint32_t(game_.titleId);const bool oras=id==0x11C400 || id==0x11C500,ultra=id==0x1B5000 || id==0x1B5100;
    const bool seven=game_.generation==7;
    const size_t size=seven?(ultra?0x6CC00:0x6BE00):(oras?0x76000:0x65600);
    const unsigned count=seven?(ultra?39:37):(oras?58:55);
    if(v.size!=size || !v.data)return s;
    const size_t metadata=size-0x200;
    if(u32(v.data+metadata+0x10)!=0x42454546)return s;
    const size_t trainer=seven?(ultra?0x1400:0x1200):0x14000;
    const size_t party=seven?(ultra?0x1600:0x1400):0x14200;
    const size_t boxes=seven?(ultra?0x5200:0x4E00):(oras?0x33000:0x22600);
    const size_t boxBytes=(seven?32u:31u)*30u*232u;
    bool trainerCovered=false,partyCovered=false,boxesCovered=false;
    size_t offset=0;
    for(unsigned i=0;i<count;++i) {
        const auto* record=v.data+metadata+0x14+i*8;
        const auto len=u32(record);const auto blockId=u16(record+4);
        if(blockId!=i || len==0 || offset>metadata || len>metadata-offset)return {};
        if(pokemonCrc16(v.data+offset,len,seven)!=u16(record+6))return {};
        const auto covers=[&](size_t start,size_t n){return start>=offset && start-offset<=len && n<=len-(start-offset);};
        if(covers(trainer,4))trainerCovered=true;
        if(covers(party,0x61C))partyCovered=true;
        if(covers(boxes,boxBytes))boxesCovered=true;
        offset+=(size_t(len)+0x1FF)&~size_t(0x1FF);
    }
    if(offset!=metadata || !trainerCovered || !partyCovered || !boxesCovered)return {};
    const auto partyCount=v.data[party+6*260];if(partyCount>6)return {};
    s.trainerId=u32(v.data+trainer);s.sequence=u32(v.data+metadata);
    for(unsigned i=0;i<partyCount;++i) {auto m=decodeStoredPokemon({v.data+party+i*260,232},game_.generation);if(!m.valid)return {};append(s,std::move(m),"party");}
    for(size_t i=0;i<(seven?32u:31u)*30u;++i)append(s,decodeStoredPokemon({v.data+boxes+i*232,232},game_.generation),"pc_box");
    s.valid=true;return s;
}
}}
