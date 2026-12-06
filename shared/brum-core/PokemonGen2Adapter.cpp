#include "PokemonGen2Adapter.hpp"
#include <array>
namespace brum { namespace pokedex {
using namespace pokemon_detail;
namespace {
bool crystal(const PokemonGameIdentity& g){return g.gameTitle.find("Crystal")!=std::string::npos;}
bool list(PokemonSnapshot& s,PokedexMemoryView v,size_t off,unsigned capacity,unsigned stride,const char* source) {
    if(!range(v,off,capacity+2+capacity*stride))return false;
    const auto* p=v.data+off;const unsigned count=p[0];if(count>capacity || p[1+count]!=0xFF)return false;
    for(unsigned i=0;i<count;++i) {
        const auto* mon=p+capacity+2+i*stride;
        if(p[1+i]==0xFD)continue; // egg marker in redundant species list
        if(mon[0]!=p[1+i] || !mon[0] || mon[0]>251)return false;
        PokemonObservation m;m.nationalDexNumber=mon[0];m.otId=be16(mon+6);m.personality=be16(mon+0x15);
        m.isShiny=(mon[0x15]&15)==10 && mon[0x16]==0xAA && (mon[0x15]&0x20)!=0;
        m.metLocationId=uint16_t(be16(mon+0x1D)&0x7F);m.metLocationName=m.metLocationId?"Landmark "+std::to_string(m.metLocationId):"Location unavailable";
        append(s,std::move(m),source);
    }
    return true;
}
}
PokemonSnapshot PokemonGen2Adapter::inspectSave(PokedexMemoryView v) const {
    PokemonSnapshot s;if(!range(v,0,0x8000))return s;
    const bool cr=crystal(game_),jp=game_.japanese;
    const size_t party=jp?(cr?0x281A:0x283E):(cr?0x2865:0x288A);
    const size_t end=jp?(cr?0x2AE2:0x2C8B):(cr?0x2B82:0x2D68);
    const size_t check=jp?0x2D0D:(cr?0x2D0D:0x2D69);
    uint16_t sum=0;for(size_t i=0x2009;i<=end;++i)sum=uint16_t(sum+v.data[i]);
    if(u16(v.data+check)!=sum)return s;
    s.trainerId=be16(v.data+0x2009);
    if(!list(s,v,party,6,48,"party"))return {};
    // Archived box blocks have no per-Pokemon checksum in this generation.
    // Validate their redundant species lists and terminators before accepting.
    const unsigned capacity=jp?30:20,boxes=jp?9:14,split=jp?6:7;
    const size_t stride=jp?0x54A:0x450;
    for(unsigned b=0;b<boxes;++b) {
        const size_t pos=(b<split?0x4000:0x6000)+(b%split)*stride;
        PokemonSnapshot box;
        if(list(box,v,pos,capacity,32,"pc_box"))s.pokemon.insert(s.pokemon.end(),box.pokemon.begin(),box.pokemon.end());
    }
    s.valid=true;return s;
}
PokemonSnapshot PokemonGen2Adapter::inspectRam(const PokedexHostContext& c) const {
    PokemonSnapshot s;if(!c.verifiedEnglishGbRam || game_.japanese)return s;
    const bool cr=crystal(game_);std::array<uint8_t,8+6*48> p{};uint8_t tid[2]{};
    if(!read(c,cr?0xDCD7:0xDA22,p.data(),p.size(),0xC000) || !read(c,cr?0xD47B:0xD1A1,tid,2,0xC000))return s;
    if(!list(s,{p.data(),p.size()},0,6,48,"party"))return {};
    s.trainerId=be16(tid);s.valid=true;return s;
}
}}
