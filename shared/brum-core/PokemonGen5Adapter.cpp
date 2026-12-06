#include "PokemonGen5Adapter.hpp"
namespace brum { namespace pokedex {
using namespace pokemon_detail;
PokemonSnapshot PokemonGen5Adapter::inspectSave(PokedexMemoryView v) const {
    PokemonSnapshot out;if(!range(v,0,0x80000))return out;
    const bool sequel=game_.gameCode.substr(0,3)=="IRE" || game_.gameCode.substr(0,3)=="IRD";
    const size_t partition=sequel?0x26000:0x24000,table=partition-0x100,tlen=sequel?0x94:0x8C;
    const uint8_t* chosen=nullptr;uint32_t seq=0;
    for(unsigned slot=0;slot<2;++slot) {
        const auto* p=v.data+slot*partition;
        if(pokemonCrc16(p+table,tlen)!=u16(p+table+tlen+0xE))continue;
        // Only records used for capture are accepted, with both local and
        // mirrored checksum. Corruption elsewhere cannot authorize a record.
        bool valid=true;
        const auto check=[&](size_t off,size_t n,unsigned id){const auto sum=pokemonCrc16(p+off,n);return sum==u16(p+off+n+2) && sum==u16(p+table+2*id);};
        if(!check(0x18E00,0x534,26) || !check(0x19400,sequel?0xB0:0x68,27))continue;
        for(unsigned b=0;b<24;++b)if(!check(0x400+b*0x1000,0xFF0,b+1)){valid=false;break;}
        if(!valid)continue;
        const auto count=u32(p+table+tlen);
        if(!chosen || newer(count,seq)) {chosen=p;seq=count;}
    }
    if(!chosen)return out;
    const auto count=chosen[0x18E04];if(count>6)return out;
    out.trainerId=u32(chosen+0x19414);out.sequence=seq;
    for(unsigned i=0;i<count;++i) {auto m=decodeStoredPokemon({chosen+0x18E08+i*220,136},5);if(!m.valid)return {};append(out,std::move(m),"party");}
    for(unsigned b=0;b<24;++b)for(unsigned i=0;i<30;++i)append(out,decodeStoredPokemon({chosen+0x400+b*0x1000+i*136,136},5),"pc_box");
    out.valid=true;return out;
}
}}
