#include "PokemonGen1Adapter.hpp"
#include <algorithm>
#include <array>
#include <cstring>
namespace brum { namespace pokedex {
using namespace pokemon_detail;
namespace {
// Species index facts from pret/pokered data/pokemon/dex_order.asm and
// constants/pokedex_constants.asm. Independently represented as National Dex IDs.
constexpr uint16_t dex[] = {0,112,115,32,35,21,100,34,80,2,103,108,102,88,94,29,31,104,111,131,59,151,130,90,72,92,123,120,9,127,114,0,0,58,95,22,16,79,64,75,113,67,122,106,107,24,47,54,96,76,0,126,0,125,82,109,0,56,86,50,128,0,0,0,83,48,149,0,0,0,84,60,124,146,144,145,132,52,98,0,0,0,37,38,25,26,0,0,147,148,140,141,116,117,0,0,27,28,138,139,39,40,133,136,135,134,66,41,23,46,61,62,13,14,15,0,85,57,51,49,87,0,0,10,11,12,68,0,55,97,42,150,143,129,0,0,89,0,99,91,0,101,36,110,53,105,0,93,63,65,17,18,121,1,3,73,0,118,119,0,0,0,0,77,78,19,20,33,30,74,137,142,0,81,0,0,4,7,5,8,6,0,0,0,0,43,44,45,69,70,71};
uint8_t checksum(const uint8_t* p,size_t n) {uint8_t sum=0;for(size_t i=0;i<n;++i)sum=uint8_t(sum+p[i]);return uint8_t(~sum);}
bool list(PokemonSnapshot& s,PokedexMemoryView v,size_t off,unsigned capacity,unsigned stride,const char* source) {
    if(!range(v,off,capacity+2+capacity*stride))return false;
    const auto* p=v.data+off;const unsigned count=p[0];
    if(count>capacity || p[1+count]!=0xFF)return false;
    for(unsigned i=0;i<count;++i) {
        const auto* mon=p+capacity+2+i*stride;const auto index=mon[0];
        if(index!=p[1+i] || index>=sizeof(dex)/sizeof(dex[0]) || !dex[index])return false;
        PokemonObservation m;m.nationalDexNumber=dex[index];m.otId=be16(mon+0xC);m.personality=be16(mon+0x1B);
        m.metLocationName="Location unavailable in Gen1 save";
        append(s,std::move(m),source);
    }
    return true;
}
}
PokemonSnapshot PokemonGen1Adapter::inspectSave(PokedexMemoryView v) const {
    PokemonSnapshot s;
    if(!range(v,0,0x8000))return s;
    const bool jp=game_.japanese;const size_t end=jp?0x3594:0x3523;
    if(checksum(v.data+0x2598,end-0x2598)!=v.data[end])return s;
    s.trainerId=be16(v.data+(jp?0x25FB:0x2605));
    if(!list(s,v,jp?0x2ED5:0x2F2C,6,44,"party"))return {};
    const unsigned capacity=jp?30:20;const unsigned boxes=jp?8:12;const size_t stride=jp?0x566:0x462;
    const unsigned current=v.data[jp?0x2842:0x284C]&0x7F;
    if(current>=boxes)return {};
    if(!list(s,v,jp?0x302D:0x30C0,capacity,33,"pc_box"))return {};
    for(unsigned b=0;b<boxes;++b) {
        if(b==current)continue;
        const auto bank=b<boxes/2?0x4000u:0x6000u;const auto index=b%(boxes/2);
        const auto pos=bank+index*stride;const auto check=bank+(boxes/2)*stride;
        if(!range(v,check,1+boxes/2) || checksum(v.data+pos,stride)!=v.data[check+1+index])continue;
        PokemonSnapshot box;
        if(list(box,v,pos,capacity,33,"pc_box"))s.pokemon.insert(s.pokemon.end(),box.pokemon.begin(),box.pokemon.end());
    }
    s.valid=true;return s;
}
PokemonSnapshot PokemonGen1Adapter::inspectRam(const PokedexHostContext& c) const {
    PokemonSnapshot s;
    if(!c.verifiedEnglishGbRam || game_.japanese)return s;
    const unsigned shift=game_.gameTitle.find("Yellow")!=std::string::npos?1:0;
    std::array<uint8_t,8+6*44> party{};uint8_t tid[2]{},map=0,owned[19]{};
    if(!read(c,0xD163 - shift,party.data(),party.size(),0xC000) || !read(c,0xD359 - shift,tid,2,0xC000) || !read(c,0xD2F7 - shift,owned,19,0xC000) || !read(c,0xD35E - shift,&map,1,0xC000))return s;
    // Empty zero-filled boot RAM is not an initialized party: terminator is FF.
    if(!list(s,{party.data(),party.size()},0,6,44,"party"))return {};
    s.trainerId=be16(tid);
    const bool hasOwned=std::any_of(owned,owned+19,[](uint8_t x){return x!=0;});
    for(const auto& m:s.pokemon)if(!hasOwned && m.otId!=s.trainerId)return {};
    for(auto& m:s.pokemon) {m.metLocationId=map;m.metLocationName="Kanto map "+std::to_string(map);}
    s.valid=true;return s;
}
}}
