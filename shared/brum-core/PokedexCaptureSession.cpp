#include "PokedexCaptureSession.hpp"
#include "PokemonGen1Adapter.hpp"
#include "PokemonGen2Adapter.hpp"
#include "PokemonGen3Adapter.hpp"
#include "PokemonGen4Adapter.hpp"
#include "PokemonGen5Adapter.hpp"
#include "PokemonGen67Adapter.hpp"
#include <algorithm>
#include <array>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <iomanip>
#include <sstream>

namespace brum { namespace pokedex {
using namespace pokemon_detail;
namespace {
std::string textAt(PokedexMemoryView v, size_t o, size_t n) {
    if (!range(v,o,n)) return {};
    std::string s;
    for (size_t i=0;i<n && v.data[o+i];++i) s+=char(v.data[o+i]);
    while (!s.empty() && s.back()==' ') s.pop_back();
    return s;
}
bool system(const std::string& s,const char* a,const char* b=nullptr) {return s==a || (b && s==b);}
uint64_t u64(const uint8_t* p) {return uint64_t(u32(p)) | (uint64_t(u32(p+4))<<32);}
std::string fingerprint(const PokemonSnapshot& s) {
    std::vector<std::string> keys;
    for (const auto& m:s.pokemon) keys.push_back(m.instanceKey+(m.isShiny?"s":"n"));
    std::sort(keys.begin(),keys.end());
    std::string f=std::to_string(s.trainerId)+":";
    for (const auto& k:keys) f+=k+";";
    return f;
}
std::filesystem::path utf8ToPath(const std::string& s) {
#if defined(__cpp_char8_t)
    return std::filesystem::path(std::u8string(reinterpret_cast<const char8_t*>(s.data()), s.size()));
#else
    return std::filesystem::u8path(s);
#endif
}
std::string pathToUtf8Key(const std::filesystem::path& p) {
#if defined(__cpp_char8_t)
    const auto u8=p.generic_u8string();
    return std::string(reinterpret_cast<const char*>(u8.data()),u8.size());
#else
    return p.generic_u8string();
#endif
}
bool isNewGameSaveSequence(uint8_t generation,uint64_t sequence) {
    if (generation<=2) return true;
    if (generation==4) {
        const uint32_t major=static_cast<uint32_t>(sequence>>32);
        return major<=2u;
    }
    return sequence<=2u;
}
bool isVerifiableFirstNewGameSave(const PokemonGameIdentity& game,const PokemonSnapshot& s) {
    if (s.pokemon.empty() || s.pokemon.size()>6u) return false;
    if (!isNewGameSaveSequence(game.generation,s.sequence)) return false;
    for (const auto& m:s.pokemon) {
        if (m.storageSource!="party") return false;
    }
    return true;
}
std::vector<uint8_t> readLatest3dsMain(const PokedexHostContext& c,const PokemonGameIdentity& g,bool forceRead,
                                       std::string& cachedPath,uint64_t& cachedSize,int64_t& cachedMtimeTicks,bool& hasCached,bool& unchanged) {
    unchanged=false;
    if (c.saveDirectory.empty()) return {};
    std::ostringstream low; low<<std::hex<<std::setw(8)<<std::setfill('0')<<uint32_t(g.titleId);
    const auto root=utf8ToPath(c.saveDirectory);
    const char* zero="00000000000000000000000000000000";
    std::vector<std::filesystem::path> candidates;
    for (const char* vendor:{"Citra","Azahar","citra","azahar"}) {
        candidates.push_back(root/vendor/"sdmc"/"Nintendo 3DS"/zero/zero/"title"/"00040000"/low.str()/"data"/"00000001"/"main");
    }
    candidates.push_back(root/"sdmc"/"Nintendo 3DS"/zero/zero/"title"/"00040000"/low.str()/"data"/"00000001"/"main");
    std::filesystem::path bestPath;
    uint64_t bestSize=0;
    std::filesystem::file_time_type bestTime{};
    int64_t bestTicks=0;
    bool found=false;
    bool newestIsPartial=false;
    std::filesystem::file_time_type newestAnyTime{};
    bool foundAny=false;
    for (const auto& p:candidates) {
        std::error_code ec;
        if (!std::filesystem::is_regular_file(p,ec) || ec) continue;
        const auto size=static_cast<uint64_t>(std::filesystem::file_size(p,ec));
        if (ec) continue;
        const auto mtime=std::filesystem::last_write_time(p,ec);
        if (ec) continue;
        const bool validSize=(size==0x65600u || size==0x76000u || size==0x6BE00u || size==0x6CC00u);
        if (!foundAny || mtime>newestAnyTime) {
            newestAnyTime=mtime;
            foundAny=true;
            newestIsPartial=!validSize;
        } else if (mtime==newestAnyTime && validSize) {
            newestIsPartial=false;
        }
        if (!validSize) continue;
        const auto ticks=static_cast<int64_t>(mtime.time_since_epoch().count());
        const auto key=pathToUtf8Key(p);
        if (hasCached && key!=cachedPath && ticks<=cachedMtimeTicks) continue;
        if (!found || mtime>bestTime) {
            bestPath=p;bestSize=size;bestTime=mtime;bestTicks=ticks;found=true;
        }
    }
    if (!found) {
        if (newestIsPartial || hasCached) unchanged=true;
        return {};
    }
    if (newestIsPartial && newestAnyTime>bestTime) {
        unchanged=true;
        return {};
    }
    const auto bestKey=pathToUtf8Key(bestPath);
    if (!forceRead && hasCached && bestKey==cachedPath && bestSize==cachedSize && bestTicks==cachedMtimeTicks) {
        unchanged=true;
        return {};
    }
    std::ifstream f(bestPath,std::ios::binary);
    if (!f) { unchanged=true; return {}; }
    std::vector<uint8_t> bytes(static_cast<size_t>(bestSize));
    f.read(reinterpret_cast<char*>(bytes.data()),static_cast<std::streamsize>(bytes.size()));
    if (!f || static_cast<uint64_t>(f.gcount())!=bestSize || f.peek()!=std::ifstream::traits_type::eof()) {
        unchanged=true;
        return {};
    }
    std::error_code ec;
    const auto afterSize=static_cast<uint64_t>(std::filesystem::file_size(bestPath,ec));
    if (ec || afterSize!=bestSize) { unchanged=true; return {}; }
    const auto afterTime=std::filesystem::last_write_time(bestPath,ec);
    if (ec || afterTime!=bestTime) { unchanged=true; return {}; }
    cachedPath=bestKey;cachedSize=bestSize;cachedMtimeTicks=bestTicks;hasCached=true;
    return bytes;
}
}
PokemonGameIdentity identifyPokemonGame(const PokedexHostContext& c) {
    PokemonGameIdentity g;
    PokedexMemoryView h{c.romHeader.data(),c.romHeader.size()};
    if (system(c.systemId,"gb","gbc") && range(h,0x134,0x1C)) {
        uint8_t checksum=0;for(size_t i=0x134;i<=0x14C;++i)checksum=uint8_t(checksum-h.data[i]-1);
        if(checksum!=h.data[0x14D])return g;
        const auto t=textAt(h,0x134,15); g.gameCode=t; g.romRevision=h.data[0x14C];
        g.japanese=h.data[0x14A]==0;
        if (t=="POKEMON RED") {g.generation=1;g.gameTitle="Pokemon Red";}
        else if(t=="POKEMON BLUE") {g.generation=1;g.gameTitle="Pokemon Blue";}
        else if(t=="POKEMON GREEN" || t=="POKEMON GREE") {g.generation=1;g.gameTitle="Pokemon Green";g.japanese=true;}
        else if(t=="POKEMON YELLOW" || t=="POKEMON YELL" || t=="POKEMON YEL") {g.generation=1;g.gameTitle="Pokemon Yellow";}
        else if(t.compare(0,11,"POKEMON_GLD")==0 || t=="POKEMON GOLD") {g.generation=2;g.gameTitle="Pokemon Gold";}
        else if(t.compare(0,11,"POKEMON_SLV")==0 || t=="POKEMON SILVER") {g.generation=2;g.gameTitle="Pokemon Silver";}
        else if(t.compare(0,10,"PM_CRYSTAL")==0) {g.generation=2;g.gameTitle="Pokemon Crystal";}
        // Save offsets for Gen1 are language dependent; RAM offsets below are
        // verified for English only (destination code alone is not a language).
        g.englishRamLayout=c.verifiedEnglishGbRam && !g.japanese;
        g.supported=g.generation!=0;
    } else if(system(c.systemId,"gba") && range(h,0xA0,0x1E) && h.data[0xB2]==0x96) {
        uint8_t checksum=0;for(size_t i=0xA0;i<=0xBC;++i)checksum=uint8_t(checksum-h.data[i]);
        if(uint8_t(checksum-0x19)!=h.data[0xBD])return g;
        g.gameCode=textAt(h,0xAC,4);g.romRevision=h.data[0xBC];
        const auto p=g.gameCode.substr(0,3);
        if(p=="BPR")g.gameTitle="Pokemon FireRed";
        else if(p=="BPG")g.gameTitle="Pokemon LeafGreen";
        else if(p=="BPE")g.gameTitle="Pokemon Emerald";
        else if(p=="AXV")g.gameTitle="Pokemon Ruby";
        else if(p=="AXP")g.gameTitle="Pokemon Sapphire";
        g.supported=!g.gameTitle.empty() && g.gameCode.size()==4 && std::string("EJDFIS").find(g.gameCode[3])!=std::string::npos;
        g.generation=g.supported?3:0;g.japanese=g.gameCode.size()==4 && g.gameCode[3]=='J';
        g.englishRamLayout=g.supported && g.gameCode[3]=='E' && g.romRevision<=1;
    } else if(system(c.systemId,"nds","ds") && range(h,0,0x160)) {
        // NDS headers use reflected CRC16/A001, init FFFF, without final inversion.
        // Gen7's reflected save checksum includes that inversion; undo it here only.
        if(uint16_t(pokemonCrc16(h.data,0x15E,true)^0xFFFFu)!=u16(h.data+0x15E))return g;
        g.gameCode=textAt(h,0xC,4);g.romRevision=h.data[0x1E];
        const auto p=g.gameCode.substr(0,3);
        if(p=="ADA") {g.generation=4;g.gameTitle="Pokemon Diamond";}
        else if(p=="APA") {g.generation=4;g.gameTitle="Pokemon Pearl";}
        else if(p=="CPU") {g.generation=4;g.gameTitle="Pokemon Platinum";}
        else if(p=="IPK") {g.generation=4;g.gameTitle="Pokemon HeartGold";}
        else if(p=="IPG") {g.generation=4;g.gameTitle="Pokemon SoulSilver";}
        else if(p=="IRB") {g.generation=5;g.gameTitle="Pokemon Black";}
        else if(p=="IRA") {g.generation=5;g.gameTitle="Pokemon White";}
        else if(p=="IRE") {g.generation=5;g.gameTitle="Pokemon Black 2";}
        else if(p=="IRD") {g.generation=5;g.gameTitle="Pokemon White 2";}
        g.supported=g.generation!=0 && g.gameCode.size()==4 && std::string("EJPDFISKO").find(g.gameCode[3])!=std::string::npos;
        if(!g.supported)g.generation=0;
    } else if(system(c.systemId,"3ds")) {
        uint64_t id=0;
        // NCSD media ID is not the program ID. Prefer the first NCCH program ID.
        if(range(h,0x4000,0x120) && textAt(h,0x4100,4)=="NCCH") id=u64(h.data+0x4118);
        else if(range(h,0,0x120) && textAt(h,0x100,4)=="NCCH") id=u64(h.data+0x118);
        if(!id && range(h,0,0x110) && textAt(h,0x100,4)=="NCSD") id=u64(h.data+0x108);
        struct Title{uint32_t low;uint8_t gen;const char* name;};
        constexpr Title titles[]={{0x55D00,6,"Pokemon X"},{0x55E00,6,"Pokemon Y"},{0x11C400,6,"Pokemon Omega Ruby"},{0x11C500,6,"Pokemon Alpha Sapphire"},{0x164800,7,"Pokemon Sun"},{0x175E00,7,"Pokemon Moon"},{0x1B5000,7,"Pokemon Ultra Sun"},{0x1B5100,7,"Pokemon Ultra Moon"}};
        for(const auto& t:titles)if(id==(0x0004000000000000ull|t.low)) {
            g.supported=true;g.titleId=id;g.generation=t.gen;g.gameTitle=t.name;
            std::ostringstream s;s<<std::hex<<std::setw(16)<<std::setfill('0')<<id;g.gameCode=s.str();break;
        }
    }
    return g;
}
uint16_t pokemonCrc16(const uint8_t* p,size_t n,bool gen7) {
    uint16_t crc=0xFFFF;
    for(size_t i=0;i<n;++i) {
        if(gen7) {crc^=p[i];for(unsigned bit=0;bit<8;++bit)crc=uint16_t((crc>>1)^((crc&1)?0xA001:0));}
        else {crc^=uint16_t(p[i])<<8;for(unsigned bit=0;bit<8;++bit)crc=uint16_t((crc<<1)^((crc&0x8000)?0x1021:0));}
    }
    return gen7?uint16_t(~crc):crc;
}
std::string pokemonInstanceKey(uint32_t id,uint32_t ot,uint16_t species) {
    return std::to_string(id)+":"+std::to_string(ot)+":"+std::to_string(species);
}
PokemonObservation decodeStoredPokemon(PokedexMemoryView raw,uint8_t gen) {
    PokemonObservation m;
    const size_t block=gen>=6?56:32, length=8+4*block;
    if(gen<4 || gen>7 || !range(raw,0,length) || u16(raw.data+4)!=0) return m;
    const uint32_t id=u32(raw.data);const uint16_t expected=u16(raw.data+6);
    uint32_t seed=gen>=6?id:expected;uint16_t sum=0;
    std::array<uint8_t,224> shuffled{},plain{};
    for(size_t i=0;i<4*block;i+=2) {
        seed=seed*0x41C64E6Du+0x6073u;
        const auto word=uint16_t(u16(raw.data+8+i)^uint16_t(seed>>16));
        shuffled[i]=uint8_t(word);shuffled[i+1]=uint8_t(word>>8);sum=uint16_t(sum+word);
    }
    if(sum!=expected)return m;
    const unsigned shift=((id>>13)&31)%24;
    std::array<unsigned,4> order{{0,1,2,3}};
    for(unsigned i=0;i<shift;++i)std::next_permutation(order.begin(),order.end());
    for(size_t slot=0;slot<4;++slot)std::copy_n(shuffled.data()+slot*block,block,plain.data()+order[slot]*block);
    const auto species=u16(plain.data());
    const uint16_t max=gen==4?493:gen==5?649:gen==6?721:807;
    if(species==0 || species>max)return m;
    const uint32_t iv=u32(plain.data()+(gen>=6?0x6C:0x30));
    m.valid=true;m.isEgg=(iv&0x40000000u)!=0;
    if(m.isEgg)return m;
    m.nationalDexNumber=species;m.personality=gen>=6?u32(plain.data()+0x10):id;m.otId=u32(plain.data()+4);
    const auto x=(m.otId&0xFFFF)^(m.otId>>16)^(m.personality&0xFFFF)^(m.personality>>16);
    m.isShiny=x<(gen>=6?16u:8u);
    if(gen==4) {m.metLocationId=u16(plain.data()+0x3E);if(!m.metLocationId)m.metLocationId=u16(plain.data()+0x78);}
    else m.metLocationId=u16(plain.data()+(gen==5?0x78:0xD2));
    m.metLocationName="Location "+std::to_string(m.metLocationId);
    m.instanceKey=pokemonInstanceKey(id,m.otId,species);
    return m;
}
namespace pokemon_detail {
bool read(const PokedexHostContext& c,uint32_t addr,uint8_t* out,size_t n,uint32_t base) {
    if(c.readMemoryMap && c.readMemoryMap(addr,out,n))return true;
    if(c.getSystemRam && addr>=base) {const auto v=c.getSystemRam();const size_t off=addr-base;if(range(v,off,n)){std::memcpy(out,v.data+off,n);return true;}}
    return false;
}
void append(PokemonSnapshot& s,PokemonObservation m,const char* source) {
    if(!m.nationalDexNumber)return;
    m.storageSource=source;
    if(m.instanceKey.empty())m.instanceKey=pokemonInstanceKey(m.personality,m.otId,m.nationalDexNumber);
    s.pokemon.push_back(std::move(m));
}
}
PokedexCaptureSession::PokedexCaptureSession(PokedexHostContext c,PokemonGameIdentity g,std::unique_ptr<IPokemonGameAdapter> a,CaptureCallback cb):context_(std::move(c)),game_(std::move(g)),adapter_(std::move(a)),callback_(std::move(cb)){}
std::unique_ptr<PokedexCaptureSession> PokedexCaptureSession::createSession(PokedexHostContext c,CaptureCallback cb) {
    auto g=identifyPokemonGame(c);if(!g.supported)return nullptr;
    std::unique_ptr<IPokemonGameAdapter> a;
    switch(g.generation) {
        case 1:a=std::make_unique<PokemonGen1Adapter>(g);break;
        case 2:a=std::make_unique<PokemonGen2Adapter>(g);break;
        case 3:a=std::make_unique<PokemonGen3Adapter>(g);break;
        case 4:a=std::make_unique<PokemonGen4Adapter>(g);break;
        case 5:a=std::make_unique<PokemonGen5Adapter>(g);break;
        default:a=std::make_unique<PokemonGen67Adapter>(g);break;
    }
    return std::unique_ptr<PokedexCaptureSession>(new PokedexCaptureSession(std::move(c),g,std::move(a),std::move(cb)));
}
void PokedexCaptureSession::reset() {frames_=0;anchored_=false;startedWithoutValidSave_=false;trainer_=0;seen_.clear();pending_.clear();pendingBaseline_.clear();baselineScans_=0;cached3dsPath_.clear();cached3dsSize_=0;cached3dsMtimeTicks_=0;hasCached3ds_=false;}
bool PokedexCaptureSession::seedFromSaveBytes(PokedexMemoryView bytes) {
    auto snap=adapter_->inspectSave(bytes);
    if (!snap.valid) return false;
    observe(snap,true,true,false);
    return anchored_;
}
void PokedexCaptureSession::markStartedWithoutValidSave() {
    if (!anchored_) startedWithoutValidSave_=true;
}
void PokedexCaptureSession::seedFromCurrentSave(){
    poll(true,false);
    if (!anchored_) startedWithoutValidSave_=true;
}
void PokedexCaptureSession::doFrame(){++frames_;const auto interval=context_.scanIntervalFrames?context_.scanIntervalFrames:1;if(frames_==1 || frames_%interval==0)poll(false,false);}
void PokedexCaptureSession::onSessionFlushOrExit(){poll(false,true);}
void PokedexCaptureSession::poll(bool seedOnly,bool flush) {
    // RAM and disk have independent clocks. Once valid RAM exists, an older
    // saved trainer must not reseed a new live game on every poll.
    auto ram=adapter_->inspectRam(context_);
    if(ram.valid && !seedOnly)observe(ram,false,false,flush);
    PokemonSnapshot save;
    bool unchanged3ds=false;
    if(game_.generation>=6) {
        const auto bytes=readLatest3dsMain(context_,game_,seedOnly || flush,cached3dsPath_,cached3dsSize_,cached3dsMtimeTicks_,hasCached3ds_,unchanged3ds);
        if(!bytes.empty()) save=adapter_->inspectSave({bytes.data(),bytes.size()});
    }
    else if(context_.getSaveRam) save=adapter_->inspectSave(context_.getSaveRam());
    if(save.valid && (seedOnly || !ram.valid || save.trainerId==ram.trainerId))observe(save,seedOnly,true,flush);
    else if(unchanged3ds && !ram.valid)return;
    else if(ram.valid && seedOnly)observe(ram,true,false,flush);
    else if(ram.valid)return;
    else {pending_.clear();pendingBaseline_.clear();baselineScans_=0;}
}
void PokedexCaptureSession::observe(const PokemonSnapshot& s,bool seedOnly,bool trustedSave,bool flush) {
    if(!s.valid)return;
    if(!anchored_ || s.trainerId!=trainer_) {
        const bool eligibleFirstNewGame=!anchored_ && !seedOnly && trustedSave && startedWithoutValidSave_ && (frames_>0 || flush) && isVerifiableFirstNewGameSave(game_,s);
        if (eligibleFirstNewGame) {
            trainer_=s.trainerId;seen_.clear();pending_.clear();anchored_=true;startedWithoutValidSave_=false;
        } else {
            const auto f=fingerprint(s);
            if(seedOnly || trustedSave)baselineScans_=3;
            else if(f==pendingBaseline_)++baselineScans_;
            else {pendingBaseline_=f;baselineScans_=1;}
            if(baselineScans_<3)return;
            trainer_=s.trainerId;seen_.clear();pending_.clear();startedWithoutValidSave_=false;
            for(const auto& m:s.pokemon)seen_.insert(m.instanceKey);
            anchored_=true;return;
        }
    }
    if(seedOnly) {for(const auto& m:s.pokemon)seen_.insert(m.instanceKey);pending_.clear();return;}
    std::unordered_set<std::string> active;
    std::vector<UniversalCaptureEvent> emit;
    for(const auto& m:s.pokemon) {
        if(!active.insert(m.instanceKey).second || seen_.count(m.instanceKey))continue;
        auto& count=pending_[m.instanceKey];++count;
        // CRC-validated saves are atomic evidence. RAM needs three consecutive
        // valid observations; flush does not waive that rule.
        if(!trustedSave && count<3)continue;
        seen_.insert(m.instanceKey);pending_.erase(m.instanceKey);
        UniversalCaptureEvent e;
        e.nationalDexNumber=m.nationalDexNumber;e.isShiny=m.isShiny;e.metLocationId=m.metLocationId;e.metLocationName=m.metLocationName;e.storageSource=m.storageSource;e.instanceKey=m.instanceKey;
        e.gameCode=game_.gameCode;e.gameTitle=game_.gameTitle;e.generation=game_.generation;e.romRevision=game_.romRevision;emit.push_back(std::move(e));
    }
    if(!trustedSave)for(auto i=pending_.begin();i!=pending_.end();) {if(!active.count(i->first))i=pending_.erase(i);else ++i;}
    (void)flush;
    for(const auto& e:emit)if(callback_)callback_(e);
}
}}
