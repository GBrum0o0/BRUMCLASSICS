#include "PokemonGen4Adapter.hpp"
namespace brum { namespace pokedex {
using namespace pokemon_detail;
namespace {
const uint8_t* block(PokedexMemoryView v,size_t off,size_t size,size_t footer,uint64_t& sequence) {
    const uint8_t* best=nullptr;uint32_t major=0,minor=0;
    for(size_t slot=0;slot<2;++slot) {
        const size_t start=off+slot*0x40000;if(!range(v,start,size))continue;
        const auto* b=v.data+start;const auto magic=u32(b+size-8);
        if((magic!=0x20060623 && magic!=0x20070903) || pokemonCrc16(b,size-footer)!=u16(b+size-2))continue;
        const auto a=u32(b+size-0x14),c=u32(b+size-0x10);
        if(!best || newer(a,major) || (a==major && newer(c,minor))) {best=b;major=a;minor=c;}
    }
    sequence=(uint64_t(major)<<32)|minor;return best;
}
}
PokemonSnapshot PokemonGen4Adapter::inspectSave(PokedexMemoryView v) const {
    PokemonSnapshot s;if(!range(v,0,0x80000))return s;
    const auto p=game_.gameCode.substr(0,3);const bool pt=p=="CPU",hg=p=="IPK" || p=="IPG";
    const size_t gsize=hg?0xF628:pt?0xCF2C:0xC100,ssize=hg?0x12310:pt?0x121E4:0x121E0;
    uint64_t gseq=0,sseq=0;
    const auto* general=block(v,0,gsize,hg?0x10:0x14,gseq);
    const auto* boxes=block(v,hg?0xF700:gsize,ssize,hg?0x10:0x14,sseq);
    if(!general || !boxes)return s;
    const size_t party=pt?0xA0:0x98;const auto count=general[party-4];if(count>6)return s;
    s.trainerId=u32(general+(pt?0x78:0x74));s.sequence=gseq;
    for(unsigned i=0;i<count;++i) {
        const auto* raw=general+party+i*236;
        auto m=decodeStoredPokemon({raw,136},4);
        if(!m.valid)return {};
        append(s,std::move(m),"party");
    }
    for(unsigned b=0;b<18;++b)for(unsigned i=0;i<30;++i) {
        const size_t pos=(hg?b*0x1000:4+b*30*136)+i*136;
        append(s,decodeStoredPokemon({boxes+pos,136},4),"pc_box");
    }
    (void)sseq;s.valid=true;return s;
}
}}
