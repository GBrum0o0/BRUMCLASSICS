#include "PokemonGen3Adapter.hpp"
#include "PokemonFireRedAdapter.hpp"
#include <array>
#include <cstring>
namespace brum { namespace pokedex {
using namespace pokemon_detail;
namespace {
PokemonObservation convert(const DecodedGen3Pokemon& d,bool hoenn) {
    PokemonObservation m;if(!d.valid || d.isEgg)return m;
    m.nationalDexNumber=d.nationalDexNumber;m.personality=d.personality;m.otId=d.otId;m.isShiny=d.isShiny;m.metLocationId=d.metLocationId;
    // Never mislabel Hoenn IDs using the FireRed table.
    m.metLocationName=hoenn?"Hoenn map section "+std::to_string(d.metLocationId):d.metLocationName;
    return m;
}
uint16_t sectorSum(const uint8_t* p,size_t n) {uint32_t s=0;for(size_t i=0;i<n;i+=4)s+=u32(p+i);return uint16_t(s+(s>>16));}
}
PokemonSnapshot PokemonGen3Adapter::inspectSave(PokedexMemoryView v) const {
    PokemonSnapshot out;if(!range(v,0,0xE000))return out;
    const auto p=game_.gameCode.substr(0,3);const bool fr=p=="BPR" || p=="BPG",emerald=p=="BPE";
    const size_t small=fr?0xF24:emerald?0xF2C:0x890,lastLarge=fr?0xEE8:emerald?0xF08:0xC40;
    std::array<const uint8_t*,14> chosen{};bool found=false;uint32_t best=0;
    const unsigned slots=v.size>=0x1C000?2:1;
    for(unsigned slot=0;slot<slots;++slot) {
        std::array<const uint8_t*,14> blocks{};bool valid=true;uint32_t counter=0;
        for(size_t i=0;i<14;++i) {
            const auto* sec=v.data+slot*0xE000+i*0x1000;const auto id=u16(sec+0xFF4);
            if(id>=14 || blocks[id] || u32(sec+0xFF8)!=0x08012025u){valid=false;break;}
            const auto seq=u32(sec+0xFFC);
            if(i && seq!=counter){valid=false;break;}counter=seq;
            const size_t len=id==0?small:id==4?lastLarge:id==13?0x7D0:0xF80;
            if(sectorSum(sec,len)!=u16(sec+0xFF6)){valid=false;break;}blocks[id]=sec;
        }
        if(valid && (!found || newer(counter,best))) {chosen=blocks;found=true;best=counter;}
    }
    if(!found)return out;
    std::array<uint8_t,4*0xF80> large{};std::array<uint8_t,9*0xF80> storage{};
    for(size_t i=0;i<4;++i)std::memcpy(large.data()+i*0xF80,chosen[i+1],0xF80);
    for(size_t i=0;i<9;++i)std::memcpy(storage.data()+i*0xF80,chosen[i+5],0xF80);
    const size_t party=fr?0x34:0x234;const auto count=large[party];if(count>6)return out;
    out.trainerId=u32(chosen[0]+0xA);out.sequence=best;
    for(unsigned i=0;i<count;++i) {
        auto m=convert(decodeBoxPokemon(large.data()+party+4+i*100),!fr);
        if(!m.nationalDexNumber && !decodeBoxPokemon(large.data()+party+4+i*100).isEgg)return {};
        append(out,std::move(m),"party");
    }
    for(size_t i=0;i<420;++i)append(out,convert(decodeBoxPokemon(storage.data()+4+i*80),!fr),"pc_box");
    out.valid=true;return out;
}
PokemonSnapshot PokemonGen3Adapter::inspectRam(const PokedexHostContext& c) const {
    PokemonSnapshot out;if(!game_.englishRamLayout)return out;
    const auto p=game_.gameCode.substr(0,3);const bool fr=p=="BPR" || p=="BPG",em=p=="BPE";
    uint32_t small=0,storage=0;uint8_t buf[4]{};
    if(fr || em) {
        if(!read(c,fr?0x0300500C:0x03005D90,buf,4,0x02000000))return out;small=u32(buf);
        if(!read(c,fr?0x03005010:0x03005D94,buf,4,0x02000000))return out;storage=u32(buf);
    } else {small=0x02024EA4;storage=0x020300A0;}
    if(small<0x02000000 || small>0x02040000-0x90)return out;
    if(!read(c,small+0xA,buf,4,0x02000000))return out;out.trainerId=u32(buf);
    const uint32_t countAddress=fr?0x02024029:em?0x020244E9:0x03004350;
    const uint32_t partyAddress=fr?0x02024284:em?0x020244EC:0x03004360;
    uint8_t count=0;if(!read(c,countAddress,&count,1,0x02000000) || count>6)return {};
    // SaveBlock pointer and player ID must both be initialized to anchor empty RAM.
    if(!out.trainerId)return {};
    std::array<uint8_t,100> mon{};
    for(unsigned i=0;i<count;++i) {
        if(!read(c,partyAddress+i*100,mon.data(),80,0x02000000))return {};
        const auto d=decodeBoxPokemon(mon.data());if(!d.valid)return {};
        append(out,convert(d,!fr),"party");
    }
    if(storage>=0x02000000 && storage<=0x02040000-(4+420*80)) {
        for(unsigned i=0;i<420;++i)if(read(c,storage+4+i*80,mon.data(),80,0x02000000))append(out,convert(decodeBoxPokemon(mon.data()),!fr),"pc_box");
    }
    out.valid=true;return out;
}
}}
