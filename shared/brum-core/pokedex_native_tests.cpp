#include "PokedexCaptureSession.hpp"
#include "PokemonGen1Adapter.hpp"
#include "PokemonGen2Adapter.hpp"
#include "PokemonGen3Adapter.hpp"
#include "PokemonGen4Adapter.hpp"
#include "PokemonGen5Adapter.hpp"
#include "PokemonGen67Adapter.hpp"
#include "PokemonFireRedAdapter.hpp"
#include <algorithm>
#include <array>
#include <chrono>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <vector>
using namespace brum::pokedex;
using Bytes=std::vector<uint8_t>;
static unsigned checks=0,failures=0;
void check(bool ok,const char* msg){++checks;if(!ok){++failures;std::cerr<<"FAIL "<<checks<<": "<<msg<<"\n";}}
void w16(uint8_t* p,uint16_t v){p[0]=uint8_t(v);p[1]=uint8_t(v>>8);}
void w32(uint8_t* p,uint32_t v){w16(p,uint16_t(v));w16(p+2,uint16_t(v>>16));}
void wb(uint8_t* p,uint16_t v){p[0]=uint8_t(v>>8);p[1]=uint8_t(v);}
PokedexMemoryView view(const Bytes& b){return {b.data(),b.size()};}
uint16_t crc(const uint8_t* data,size_t n,bool seven=false){ // independent bit-at-a-time fixture CRC
    unsigned c=0xFFFF;
    for(size_t i=0;i<n;++i)for(unsigned j=0;j<8;++j){
        if(seven){const unsigned b=(data[i]>>j)&1;const unsigned f=(c&1)^b;c>>=1;if(f)c^=0xA001;}
        else {const unsigned b=(data[i]>>(7-j))&1;const unsigned f=((c>>15)&1)^b;c=(c<<1)&0xFFFF;if(f)c^=0x1021;}
    }
    return uint16_t(seven?~c:c);
}
Bytes pk(unsigned gen,uint16_t species,uint32_t encryption,uint32_t pid,uint32_t ot,bool egg=false){
    const size_t block=gen>=6?56:32;Bytes plain(block*4),raw(8+4*block);
    w16(plain.data(),species);w32(plain.data()+4,ot);
    if(gen>=6)w32(plain.data()+0x10,pid);
    w32(plain.data()+(gen>=6?0x6C:0x30),egg?0x40000000:0x12345);
    w16(plain.data()+(gen>=6?0xD2:gen==5?0x78:0x3E),42);
    std::array<unsigned,4> permutation{{0,1,2,3}};
    for(unsigned i=0;i<((encryption>>13)&31)%24;++i)std::next_permutation(permutation.begin(),permutation.end());
    uint16_t sum=0;for(size_t i=0;i<plain.size();i+=2)sum=uint16_t(sum+plain[i]+(unsigned(plain[i+1])<<8));
    w32(raw.data(),encryption);w16(raw.data()+6,sum);uint32_t state=gen>=6?encryption:sum;
    for(size_t slot=0;slot<4;++slot)for(size_t i=0;i<block;i+=2){
        const size_t from=permutation[slot]*block+i,to=8+slot*block+i;
        state=state*1103515245u+24691u;
        const uint16_t word=uint16_t((unsigned(plain[from])|(unsigned(plain[from+1])<<8))^(state>>16));w16(raw.data()+to,word);
    }
    return raw;
}
PokedexHostContext context(const std::string& system,const std::string& code,unsigned rev=0){
    PokedexHostContext c;c.systemId=system;c.romHeader.resize(0x5000);c.scanIntervalFrames=1;
    if(system=="gba"){std::memcpy(c.romHeader.data()+0xAC,code.data(),4);c.romHeader[0xB2]=0x96;c.romHeader[0xBC]=uint8_t(rev);}
    else if(system=="nds"){std::memcpy(c.romHeader.data()+0xC,code.data(),4);c.romHeader[0x1E]=uint8_t(rev);}
    else if(system=="gb" || system=="gbc"){std::memcpy(c.romHeader.data()+0x134,code.data(),code.size());c.romHeader[0x14A]=1;c.romHeader[0x14C]=uint8_t(rev);}
    if(system=="gba"){uint8_t sum=0;for(size_t i=0xA0;i<=0xBC;++i)sum=uint8_t(sum-c.romHeader[i]);c.romHeader[0xBD]=uint8_t(sum-0x19);}
    if(system=="gb" || system=="gbc"){uint8_t sum=0;for(size_t i=0x134;i<=0x14C;++i)sum=uint8_t(sum-c.romHeader[i]-1);c.romHeader[0x14D]=sum;}
    if(system=="nds")w16(c.romHeader.data()+0x15E,uint16_t(crc(c.romHeader.data(),0x15E,true)^0xFFFFu));
    return c;
}
PokedexHostContext threeDS(uint32_t low){auto c=context("3ds","");std::memcpy(c.romHeader.data()+0x100,"NCSD",4);w32(c.romHeader.data()+0x108,low);w32(c.romHeader.data()+0x10C,0x00040000);return c;}
void sum1(Bytes& s,bool jp=false){const size_t end=jp?0x3594:0x3523;uint8_t v=0;for(size_t i=0x2598;i<end;++i)v=uint8_t(v+s[i]);s[end]=uint8_t(~v);}
Bytes save1(uint8_t species=0,bool jp=false){
    Bytes s(0x8000);const size_t party=jp?0x2ED5:0x2F2C,box=jp?0x302D:0x30C0;const unsigned capacity=jp?30:20;
    wb(s.data()+(jp?0x25FB:0x2605),0x1234);s[party]=species?1:0;s[party+1+(species?1:0)]=0xFF;
    if(species){s[party+1]=species;auto* p=s.data()+party+8;p[0]=species;wb(p+0xC,0x1234);wb(p+0x1B,0x2345);}
    s[box+1]=0xFF;s[jp?0x2842:0x284C]=0;
    const unsigned boxes=jp?8:12;const size_t stride=jp?0x566:0x462;
    for(unsigned b=0;b<boxes;++b){const size_t bank=b<boxes/2?0x4000:0x6000,pos=bank+(b%(boxes/2))*stride;s[pos+1]=0xFF;uint8_t v=0;for(size_t i=0;i<stride;++i)v=uint8_t(v+s[pos+i]);s[bank+boxes/2*stride+1+b%(boxes/2)]=uint8_t(~v);}
    (void)capacity;sum1(s,jp);return s;
}
void sum2(Bytes& s,bool crystal,bool jp=false){const size_t end=jp?(crystal?0x2AE2:0x2C8B):(crystal?0x2B82:0x2D68),off=jp?0x2D0D:(crystal?0x2D0D:0x2D69);uint16_t n=0;for(size_t i=0x2009;i<=end;++i)n=uint16_t(n+s[i]);w16(s.data()+off,n);}
Bytes save2(uint8_t species,bool shiny,bool crystal=true,bool jp=false){
    Bytes s(0x8000);const size_t party=jp?(crystal?0x281A:0x283E):(crystal?0x2865:0x288A);wb(s.data()+0x2009,0x1234);
    s[party]=species?1:0;s[party+1+(species?1:0)]=0xFF;
    if(species){s[party+1]=species;auto* p=s.data()+party+8;p[0]=species;wb(p+6,0x1234);wb(p+0x15,shiny?0x2AAA:0x1AAA);wb(p+0x1D,42);}
    for(unsigned b=0;b<(jp?9u:14u);++b){const unsigned split=jp?6:7;const size_t pos=(b<split?0x4000:0x6000)+(b%split)*(jp?0x54A:0x450);s[pos+1]=0xFF;}
    sum2(s,crystal,jp);return s;
}
Bytes save3(const std::string& code,uint16_t species,uint32_t pid=0x10101010,uint32_t trainer=0x12345678){
    const bool fr=code.substr(0,3)=="BPR" || code.substr(0,3)=="BPG",em=code.substr(0,3)=="BPE";
    Bytes s(0x20000),large(4*0xF80),small(0xF80),boxes(9*0xF80);w32(small.data()+0xA,trainer);
    const size_t party=fr?0x34:0x234;large[party]=species?1:0;
    if(species)encodeBoxPokemonForTest(large.data()+party+4,pid,trainer,species,5);
    for(unsigned id=0;id<14;++id){auto* sec=s.data()+id*0x1000;const auto* src=id==0?small.data():id<5?large.data()+(id-1)*0xF80:boxes.data()+(id-5)*0xF80;std::memcpy(sec,src,0xF80);w16(sec+0xFF4,uint16_t(id));w32(sec+0xFF8,0x08012025);w32(sec+0xFFC,1);
        const size_t len=id==0?(fr?0xF24:em?0xF2C:0x890):id==4?(fr?0xEE8:em?0xF08:0xC40):id==13?0x7D0:0xF80;
        uint32_t total=0;for(size_t i=0;i<len;i+=4)total+=pokemon_detail::u32(sec+i);w16(sec+0xFF6,uint16_t(total+(total>>16)));}
    return s;
}
struct Layout4{size_t general,storage,start,party,trainer,footer;bool hg;};
Layout4 layout4(const std::string& code){const bool hg=code.substr(0,2)=="IP",pt=code.substr(0,3)=="CPU";return {hg?0xF628u:pt?0xCF2Cu:0xC100u,hg?0x12310u:pt?0x121E4u:0x121E0u,hg?0xF700u:pt?0xCF2Cu:0xC100u,pt?0xA0u:0x98u,pt?0x78u:0x74u,hg?0x10u:0x14u,hg};}
void footer4(Bytes& s,size_t off,size_t length,size_t footer,uint32_t count){auto* p=s.data()+off;w32(p+length-0x14,count);w32(p+length-0x10,count);w32(p+length-0xC,uint32_t(length));w32(p+length-8,0x20060623);w16(p+length-2,crc(p,length-footer));}
Bytes save4(const std::string& code,uint16_t species,unsigned copy=0){Bytes s(0x80000);const auto l=layout4(code);const size_t base=copy*0x40000;w32(s.data()+base+l.trainer,0x12345678);s[base+l.party-4]=species?1:0;if(species){const auto mon=pk(4,species,0x10101010,0,0x12345678);std::copy(mon.begin(),mon.end(),s.begin()+base+l.party);}footer4(s,base,l.general,l.footer,copy+1);footer4(s,base+l.start,l.storage,l.footer,copy+1);return s;}
void sum5(Bytes& s,bool sequel,size_t base=0){const size_t table=(sequel?0x25F00:0x23F00),n=sequel?0x94:0x8C;auto* p=s.data()+base;const auto block=[&](size_t off,size_t len,unsigned id){const auto v=crc(p+off,len);w16(p+off+len+2,v);w16(p+table+id*2,v);};for(unsigned b=0;b<24;++b)block(0x400+b*0x1000,0xFF0,b+1);block(0x18E00,0x534,26);block(0x19400,sequel?0xB0:0x68,27);w16(p+table+n+0xE,crc(p+table,n));}
Bytes save5(bool sequel,uint16_t species,unsigned copy=0){Bytes s(0x80000);const size_t base=copy*(sequel?0x26000:0x24000),table=sequel?0x25F00:0x23F00,n=sequel?0x94:0x8C;w32(s.data()+base+0x19414,0x12345678);s[base+0x18E04]=species?1:0;if(species){const auto mon=pk(5,species,0x10101010,0,0x12345678);std::copy(mon.begin(),mon.end(),s.begin()+base+0x18E08);}w32(s.data()+base+table+n,copy+1);sum5(s,sequel,base);return s;}
// 3DS block lengths are format facts from the research sources, not parser code.
const std::vector<unsigned> lenXY={0x002C8,0x00B88,0x0002C,0x00038,0x00150,0x00004,0x00008,0x001C0,0x000BE,0x00024,0x02100,0x00140,0x00440,0x00574,0x04E28,0x04E28,0x04E28,0x00170,0x0061C,0x00504,0x006A0,0x00644,0x00104,0x00004,0x00420,0x00064,0x003F0,0x0070C,0x00180,0x00004,0x0000C,0x00048,0x00054,0x00644,0x005C8,0x002F8,0x01B40,0x001F4,0x001F0,0x00216,0x00390,0x01A90,0x00308,0x00618,0x0025C,0x00834,0x00318,0x007D0,0x00C48,0x00078,0x00200,0x00C84,0x00628,0x34AD0,0x0E058};
const std::vector<unsigned> lenAO={0x002C8,0x00B90,0x0002C,0x00038,0x00150,0x00004,0x00008,0x001C0,0x000BE,0x00024,0x02100,0x00130,0x00440,0x00574,0x04E28,0x04E28,0x04E28,0x00170,0x0061C,0x00504,0x011CC,0x00644,0x00104,0x00004,0x00420,0x00064,0x003F0,0x0070C,0x00180,0x00004,0x0000C,0x00048,0x00054,0x00644,0x005C8,0x002F8,0x01B40,0x001F4,0x003E0,0x00216,0x00640,0x01A90,0x00400,0x00618,0x0025C,0x00834,0x00318,0x007D0,0x00C48,0x00078,0x00200,0x00C84,0x00628,0x00400,0x07AD0,0x078B0,0x34AD0,0x0E058};
const std::vector<unsigned> lenSM={0x00DE0,0x0007C,0x00014,0x000C0,0x0061C,0x00E00,0x00F78,0x00228,0x00104,0x00200,0x00020,0x00004,0x00058,0x005E6,0x36600,0x0572C,0x00008,0x01080,0x01A08,0x06408,0x06408,0x03998,0x00100,0x00100,0x10528,0x00204,0x00B60,0x03F50,0x00358,0x00728,0x00200,0x00718,0x001FC,0x00200,0x00120,0x001C8,0x00200};
const std::vector<unsigned> lenUSUM={0x00E28,0x0007C,0x00014,0x000C0,0x0061C,0x00E00,0x00F78,0x00228,0x0030C,0x001FC,0x0004C,0x00004,0x00058,0x005E6,0x36600,0x0572C,0x00008,0x01218,0x01A08,0x06408,0x06408,0x03998,0x00100,0x00100,0x10528,0x00204,0x00B60,0x03F50,0x00358,0x00728,0x00200,0x00718,0x001FC,0x00200,0x00120,0x001C8,0x00200,0x0039C,0x00400};
Bytes save67(uint32_t id,uint16_t species,uint32_t pid=0x22223333){const bool seven=id>=0x164800,ultra=id>=0x1B5000,oras=id==0x11C400 || id==0x11C500;const size_t size=seven?(ultra?0x6CC00:0x6BE00):(oras?0x76000:0x65600),trainer=seven?(ultra?0x1400:0x1200):0x14000,party=seven?(ultra?0x1600:0x1400):0x14200;
    Bytes s(size);w32(s.data()+trainer,0x12345678);s[party+6*260]=species?1:0;if(species){const auto mon=pk(seven?7:6,species,0xFEDCBA98,pid,0x12345678);std::copy(mon.begin(),mon.end(),s.begin()+party);}const size_t meta=size-0x200;w32(s.data()+meta+0x10,0x42454546);const auto lengths=seven?(ultra?lenUSUM:lenSM):(oras?lenAO:lenXY);size_t off=0;for(size_t i=0;i<lengths.size();++i){const auto n=lengths[i];auto* r=s.data()+meta+0x14+i*8;w32(r,n);w16(r+4,uint16_t(i));w16(r+6,crc(s.data()+off,n,seven));off+=(n+0x1FF)&~size_t(0x1FF);}return s;}
int main(){
    check(crc(reinterpret_cast<const uint8_t*>("123456789"),9)==0x29B1,"fixture CCITT standard vector");
    check(pokemonCrc16(reinterpret_cast<const uint8_t*>("123456789"),9)==0x29B1,"production CCITT standard vector");
    check(pokemonCrc16(reinterpret_cast<const uint8_t*>("123456789"),9,true)==0xB4C8,"Gen7 reflected polynomial differs from CCITT");
    check(uint16_t(pokemonCrc16(reinterpret_cast<const uint8_t*>("123456789"),9,true)^0xFFFFu)==0x4B37,"NDS reflected CRC standard vector without inversion");
    for(const auto& code:{"BPRE","BPGE","BPEE","AXVE","AXPE","BPRJ","BPGD","BPEF"}){const auto g=identifyPokemonGame(context("gba",code,1));check(g.supported && g.generation==3 && g.romRevision==1,"GBA variants/revisions identified");}
    for(const auto& code:{"ADAE","APAJ","CPUE","CPUJ","IPKE","IPGS","IRBO","IRAJ","IREE","IRDF"}){const auto g=identifyPokemonGame(context("nds",code));check(g.supported,"DS variants identified");}
    for(uint32_t id:{0x55D00,0x55E00,0x11C400,0x11C500,0x164800,0x175E00,0x1B5000,0x1B5100})check(identifyPokemonGame(threeDS(id)).supported,"known 3DS TitleID identified");
    check(!identifyPokemonGame(threeDS(0x55D01)).supported,"unknown 3DS TitleID rejected");
    check(!identifyPokemonGame(context("gba","ZZZE")).supported,"unknown GBA rejected");
    {auto c=context("gba","BPEE");c.romHeader[0xAA]^=1;check(!identifyPokemonGame(c).supported,"GBA header checksum rejected");}
    {auto c=context("nds","CPUE");c.romHeader[0xAA]^=1;check(!identifyPokemonGame(c).supported,"DS header CRC rejected");}
    {auto c=context("nds","CPUE");w16(c.romHeader.data()+0x15E,crc(c.romHeader.data(),0x15E));check(!identifyPokemonGame(c).supported,"DS header rejects CCITT save checksum");}
    {auto c=context("gb","POKEMON RED");c.romHeader[0x144]^=1;check(!identifyPokemonGame(c).supported,"GB header checksum rejected");}
    for(unsigned gen=4;gen<=7;++gen)for(unsigned permutation=0;permutation<24;++permutation){const auto mon=pk(gen,uint16_t(gen==4?493:gen==5?649:gen==6?721:807),(permutation<<13)|0x123,0x20203030,0x12345678);const auto m=decodeStoredPokemon(view(mon),uint8_t(gen));check(m.nationalDexNumber==(gen==4?493:gen==5?649:gen==6?721:807) && m.metLocationId==42,"independent encrypted fixture decodes each permutation");auto bad=mon;bad[20]^=1;check(!decodeStoredPokemon(view(bad),uint8_t(gen)).nationalDexNumber,"checksum rejects corrupt encrypted payload");}
    for(unsigned gen=4;gen<=7;++gen){const unsigned boundary=gen>=6?16:8;const uint32_t ot=0;const uint32_t key=0x12345678;
        const auto shiny=pk(gen,25,gen>=6?key:boundary-1,boundary-1,ot),normal=pk(gen,25,gen>=6?key:boundary,boundary,ot);
        check(decodeStoredPokemon(view(shiny),uint8_t(gen)).isShiny,"shiny upper inclusive boundary");check(!decodeStoredPokemon(view(normal),uint8_t(gen)).isShiny,"shiny exclusive boundary");
        const auto egg=pk(gen,25,key,0,ot,true);check(!decodeStoredPokemon(view(egg),uint8_t(gen)).nationalDexNumber,"egg filtered");auto bad=normal;bad[4]=1;check(!decodeStoredPokemon(view(bad),uint8_t(gen)).nationalDexNumber,"nonzero sanity rejected");}
    for(bool jp:{false,true}){auto c=context("gb",jp?"POKEMON GREE":"POKEMON RED");if(jp){c.romHeader[0x14A]=0;uint8_t sum=0;for(size_t i=0x134;i<=0x14C;++i)sum=uint8_t(sum-c.romHeader[i]-1);c.romHeader[0x14D]=sum;}const auto g=identifyPokemonGame(c);PokemonGen1Adapter a(g);auto s=save1(0x99,jp);auto p=a.inspectSave(view(s));check(p.valid && p.pokemon.size()==1 && p.pokemon[0].nationalDexNumber==1 && !p.pokemon[0].isShiny,"Gen1 mapped species 0x99 to Bulbasaur");s[0x2598]^=1;check(!a.inspectSave(view(s)).valid,"Gen1 main checksum corrupt rejected");}
    for(bool cr:{false,true})for(bool jp:{false,true}){auto c=context("gbc",cr?"PM_CRYSTAL":"POKEMON_GLD");if(jp){c.romHeader[0x14A]=0;uint8_t sum=0;for(size_t i=0x134;i<=0x14C;++i)sum=uint8_t(sum-c.romHeader[i]-1);c.romHeader[0x14D]=sum;}const auto g=identifyPokemonGame(c);PokemonGen2Adapter a(g);auto shiny=save2(25,true,cr,jp);auto p=a.inspectSave(view(shiny));check(p.valid && p.pokemon.size()==1 && p.pokemon[0].isShiny,"Gen2 shiny DVs with format-specific checksum");auto normal=save2(25,false,cr,jp);p=a.inspectSave(view(normal));check(p.valid && !p.pokemon[0].isShiny,"Gen2 attack DV without bit2 is normal");normal[0x2010]^=1;check(!a.inspectSave(view(normal)).valid,"Gen2 bad checksum rejected");}
    for(const auto& code:{"BPRE","BPGE","BPEE","AXVE","AXPE"}){const auto g=identifyPokemonGame(context("gba",code));PokemonGen3Adapter a(g);auto s=save3(code,25);const auto p=a.inspectSave(view(s));check(p.valid && p.pokemon.size()==1 && p.pokemon[0].nationalDexNumber==25,"Gen3 per-game sector lengths and party offsets");s[0xFFC]=2;check(!a.inspectSave(view(s)).valid,"Gen3 torn counters rejected");}
    for(const auto& code:{"ADAE","APAE","CPUE","IPKE","IPGE"}){const auto g=identifyPokemonGame(context("nds",code));PokemonGen4Adapter a(g);auto s=save4(code,390);const auto p=a.inspectSave(view(s));check(p.valid && p.pokemon.size()==1 && p.pokemon[0].nationalDexNumber==390,"Gen4 per-game footer CRC and party");auto backup=save4(code,25,1);std::copy(backup.begin()+0x40000,backup.end(),s.begin()+0x40000);check(a.inspectSave(view(s)).pokemon[0].nationalDexNumber==25,"Gen4 newer general selected");s[0x40010]^=1;check(a.inspectSave(view(s)).pokemon[0].nationalDexNumber==390,"Gen4 corrupted newer general falls back independently");const auto l=layout4(code);const auto boxMon=pk(4,493,0x10101011,0,0x12345678);const size_t pos=0x40000+l.start+(l.hg?0:4);std::copy(boxMon.begin(),boxMon.end(),s.begin()+pos);footer4(s,0x40000+l.start,l.storage,l.footer,3);const auto mixed=a.inspectSave(view(s));check(mixed.valid && mixed.pokemon.size()==2 && mixed.pokemon[1].nationalDexNumber==493,"Gen4 storage and general select independent valid generations");}
    for(bool sequel:{false,true}){const auto g=identifyPokemonGame(context("nds",sequel?"IREE":"IRBE"));PokemonGen5Adapter a(g);auto s=save5(sequel,649);auto p=a.inspectSave(view(s));check(p.valid && p.pokemon.size()==1 && p.pokemon[0].nationalDexNumber==649,"Gen5 BW/B2W2 valid party and checksum mirror");s[0x19414]^=1;check(!a.inspectSave(view(s)).valid,"Gen5 trainer CRC failure rejected");s=save5(sequel,649);s[(sequel?0x25F00:0x23F00)+52]^=1;check(!a.inspectSave(view(s)).valid,"Gen5 mirrored checksum failure rejected");}
    for(uint32_t id:{0x55D00,0x55E00,0x11C400,0x11C500,0x164800,0x175E00,0x1B5000,0x1B5100}){const auto g=identifyPokemonGame(threeDS(id));PokemonGen67Adapter a(g);auto s=save67(id,g.generation==6?721:807);auto p=a.inspectSave(view(s));check(p.valid && p.pokemon.size()==1,"3DS all eight games BEEF blocks and PK6/PK7");s[100]^=1;check(!a.inspectSave(view(s)).valid,"3DS corruption outside party rejected by block CRC");s=save67(id,25);s[s.size()-0x1F0]=0;check(!a.inspectSave(view(s)).valid,"3DS BEEF missing rejected");}
    // Full lifecycle transitions with on-disk snapshots from a new game.
    for(unsigned gen=1;gen<=5;++gen){auto c=context(gen==1?"gb":gen==2?"gbc":gen==3?"gba":"nds",gen==1?"POKEMON RED":gen==2?"PM_CRYSTAL":gen==3?"BPEE":gen==4?"CPUE":"IREE");
        const auto make=[&](unsigned species){return gen==1?save1(uint8_t(species?species==1?0x99:0x09:0)):gen==2?save2(uint8_t(species),false):gen==3?save3("BPEE",uint16_t(species)):gen==4?save4("CPUE",uint16_t(species)):save5(true,uint16_t(species));};
        auto s=make(0);c.getSaveRam=[&](){return view(s);};std::vector<UniversalCaptureEvent> events;auto session=PokedexCaptureSession::createSession(c,[&](const auto& e){events.push_back(e);});check(bool(session),"session created per generation");session->seedFromCurrentSave();check(session->isBaselineAnchored() && events.empty(),"valid empty save baseline emits no capture");s=make(1);session->doFrame();check(events.size()==1 && events[0].nationalDexNumber==1,"starter after empty baseline captured");session->onSessionFlushOrExit();check(events.size()==1,"flush does not duplicate");s=make(2);session->onSessionFlushOrExit();check(events.size()==2 && events.back().nationalDexNumber==2,"same instance species evolution captured on final flush");session->reset();session->doFrame();check(events.size()==2,"reset reseeds current save without false positives");}
    // P2: New-game first save with starter (no prior empty save) across Gen 4, 5, 6, 7 + seedFromSaveBytes.
    for(unsigned gen:{4u,5u,6u,7u}) {
        namespace fs=std::filesystem;
        const auto tempRoot=fs::temp_directory_path()/("brum-pokedex-p2-g"+std::to_string(gen));
        std::error_code ec; fs::remove_all(tempRoot,ec);
        auto c=gen>=6?threeDS(gen==6?0x55D00u:0x1B5000u):context("nds",gen==4?"CPUE":"IREE");
        if(gen>=6) c.saveDirectory=tempRoot.string();
        Bytes s;
        if(gen<6) c.getSaveRam=[&](){return view(s);};
        std::vector<UniversalCaptureEvent> events;
        auto session=PokedexCaptureSession::createSession(c,[&](const auto& e){events.push_back(e);});
        check(bool(session),"P2 new-game session created");
        session->seedFromCurrentSave();
        check(!session->isBaselineAnchored() && events.empty(),"blank boot leaves baseline unanchored until first save");
        if(gen==4) s=save4("CPUE",387,0);
        else if(gen==5) s=save5(true,495,0);
        else {
            const uint32_t low=gen==6?0x55D00u:0x1B5000u;
            const auto mainDir=tempRoot/"Azahar"/"sdmc"/"Nintendo 3DS"/"00000000000000000000000000000000"/"00000000000000000000000000000000"/"title"/"00040000"/(gen==6?"00055d00":"001b5000")/"data"/"00000001";
            fs::create_directories(mainDir,ec);
            const auto bytes=save67(low,gen==6?650:722);
            std::ofstream out(mainDir/"main",std::ios::binary); out.write(reinterpret_cast<const char*>(bytes.data()),static_cast<std::streamsize>(bytes.size())); out.close();
        }
        session->doFrame();
        const uint16_t expectedStarter=gen==4?387:gen==5?495:gen==6?650:722;
        check(session->isBaselineAnchored() && events.size()==1 && events[0].nationalDexNumber==expectedStarter,"first new-game save emits starter without prior empty save");
        fs::remove_all(tempRoot,ec);
    }
    // seedFromSaveBytes seeds baseline cleanly and emits only subsequent catches.
    {
        auto c=context("nds","CPUE");
        Bytes active=save4("CPUE",390,1);
        const auto mon2=pk(4,393,0x20202021,0,0x12345678);
        const auto l=layout4("CPUE");
        std::copy(mon2.begin(),mon2.end(),active.begin()+0x40000+l.party+236);
        active[0x40000+l.party-4]=2;
        footer4(active,0x40000,l.general,l.footer,2);
        c.getSaveRam=[&](){return view(active);};
        std::vector<UniversalCaptureEvent> events;
        auto session=PokedexCaptureSession::createSession(c,[&](const auto& e){events.push_back(e);});
        const auto base=save4("CPUE",390,1);
        check(session->seedFromSaveBytes(view(base)) && session->isBaselineAnchored() && events.empty(),"seedFromSaveBytes anchors historical baseline");
        session->onSessionFlushOrExit();
        check(events.size()==1 && events[0].nationalDexNumber==393,"seedFromSaveBytes + flush emits only newly captured species");
    }
    // Anti-historical-import protections: high sequence (>2), pc_box storage, and reset() after savestate load.
    {
        auto c=context("nds","CPUE"); Bytes s; c.getSaveRam=[&](){return view(s);};
        std::vector<UniversalCaptureEvent> events; auto session=PokedexCaptureSession::createSession(c,[&](const auto& e){events.push_back(e);});
        session->seedFromCurrentSave();
        s=save4("CPUE",387,0);
        const auto l=layout4("CPUE");
        footer4(s,0,l.general,l.footer,10);
        footer4(s,l.start,l.storage,l.footer,10);
        session->doFrame();
        check(session->isBaselineAnchored() && events.empty(),"historical save (major>2) after blank boot is absorbed as baseline");
    }
    {
        auto c=context("nds","CPUE"); Bytes s; c.getSaveRam=[&](){return view(s);};
        std::vector<UniversalCaptureEvent> events; auto session=PokedexCaptureSession::createSession(c,[&](const auto& e){events.push_back(e);});
        session->seedFromCurrentSave();
        s=save4("CPUE",0,0);
        const auto l=layout4("CPUE"); const auto boxMon=pk(4,493,0x10101011,0,0x12345678);
        std::copy(boxMon.begin(),boxMon.end(),s.begin()+l.start+4);
        footer4(s,l.start,l.storage,l.footer,1);
        session->doFrame();
        check(session->isBaselineAnchored() && events.empty(),"first save containing pc_box pokemon is absorbed as baseline");
    }
    {
        auto c=context("nds","CPUE"); Bytes s; c.getSaveRam=[&](){return view(s);};
        std::vector<UniversalCaptureEvent> events; auto session=PokedexCaptureSession::createSession(c,[&](const auto& e){events.push_back(e);});
        session->seedFromCurrentSave();
        session->reset(); // simulates savestate load clearing startedWithoutValidSave_
        s=save4("CPUE",387,0);
        session->doFrame();
        check(session->isBaselineAnchored() && events.empty(),"reset clears startedWithoutValidSave_ so savestate load never imports old starter");
    }
    // 3DS main file watcher: Citra vs Azahar active mtime selection, corrupted file preservation, unchanged cache skip + update emission.
    {
        namespace fs=std::filesystem;
        const auto tempRoot=fs::temp_directory_path()/"brum-pokedex-3ds-watcher";
        std::error_code ec; fs::remove_all(tempRoot,ec);
        const auto citraDir=tempRoot/"Citra"/"sdmc"/"Nintendo 3DS"/"00000000000000000000000000000000"/"00000000000000000000000000000000"/"title"/"00040000"/"00055d00"/"data"/"00000001";
        const auto azaharDir=tempRoot/"Azahar"/"sdmc"/"Nintendo 3DS"/"00000000000000000000000000000000"/"00000000000000000000000000000000"/"title"/"00040000"/"00055d00"/"data"/"00000001";
        fs::create_directories(citraDir,ec); fs::create_directories(azaharDir,ec);
        const auto citraMain=save67(0x55D00u,650,0x1111u);
        const auto azaharMain1=save67(0x55D00u,653,0x2222u);
        { std::ofstream f(citraDir/"main",std::ios::binary); f.write(reinterpret_cast<const char*>(citraMain.data()),static_cast<std::streamsize>(citraMain.size())); }
        { std::ofstream f(azaharDir/"main",std::ios::binary); f.write(reinterpret_cast<const char*>(azaharMain1.data()),static_cast<std::streamsize>(azaharMain1.size())); }
        const auto now=fs::file_time_type::clock::now();
        fs::last_write_time(citraDir/"main",now-std::chrono::seconds(60),ec);
        fs::last_write_time(azaharDir/"main",now-std::chrono::seconds(10),ec);
        auto c=threeDS(0x55D00u); c.saveDirectory=tempRoot.string();
        std::vector<UniversalCaptureEvent> events;
        auto session=PokedexCaptureSession::createSession(c,[&](const auto& e){events.push_back(e);});
        session->seedFromCurrentSave();
        check(session->isBaselineAnchored() && events.empty(),"3DS watcher anchors active Azahar baseline without emitting");
        // Write second pokemon to Azahar with newer timestamp while Citra remains stale (different species #650 would emit if Citra had been wrongly picked).
        auto azaharMain2=azaharMain1;
        const size_t party=0x14200u,meta=azaharMain2.size()-0x200u;
        azaharMain2[party+6*260]=2;
        const auto mon2=pk(6,656,0xFEDCBA99u,0x3333u,0x12345678u);
        std::copy(mon2.begin(),mon2.end(),azaharMain2.begin()+party+260);
        // Recompute BEEF block checksums on azaharMain2
        size_t off=0;
        for(size_t i=0;i<lenXY.size();++i){const auto n=lenXY[i];auto* r=azaharMain2.data()+meta+0x14+i*8;w16(r+6,crc(azaharMain2.data()+off,n,false));off+=(n+0x1FF)&~size_t(0x1FF);}
        { std::ofstream f(azaharDir/"main",std::ios::binary|std::ios::trunc); f.write(reinterpret_cast<const char*>(azaharMain2.data()),static_cast<std::streamsize>(azaharMain2.size())); }
        fs::last_write_time(azaharDir/"main",now,ec);
        session->doFrame();
        check(events.size()==1 && events[0].nationalDexNumber==656,"3DS watcher selects newest Azahar main and emits new catch");
        // Unchanged cache skips duplicate; corrupt truncated file preserves baseline with 0 false events.
        session->doFrame();
        check(events.size()==1,"3DS watcher skips unchanged file safely");
        { std::ofstream f(azaharDir/"main",std::ios::binary|std::ios::trunc); const char trunc[16]="PARTIAL_WRITE"; f.write(trunc,13); }
        session->doFrame();
        check(events.size()==1 && session->isBaselineAnchored(),"3DS watcher tolerates incomplete main file without crashing or dropping baseline");
        fs::remove_all(tempRoot,ec);
    }
    std::cout<<"pokedex_native_tests "<<(failures?"FAILED":"PASS")<<" checks="<<checks<<" failures="<<failures<<"\n";return failures?1:0;
}
