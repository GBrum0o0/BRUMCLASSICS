#ifndef BRUM_POKEDEX_CAPTURE_SESSION_HPP
#define BRUM_POKEDEX_CAPTURE_SESSION_HPP

#include <cstddef>
#include <cstdint>
#include <functional>
#include <memory>
#include <string>
#include <unordered_map>
#include <unordered_set>
#include <utility>
#include <vector>

namespace brum { namespace pokedex {

struct PokedexMemoryView {
    const uint8_t* data = nullptr;
    std::size_t size = 0;
};
// Borrowed views are consumed synchronously. The host must serialize poll/reset
// with core execution and must apply libretro descriptor.offset in readMemoryMap.
struct PokedexHostContext {
    std::string systemId;
    std::vector<uint8_t> romHeader;
    std::string saveDirectory;
    std::function<bool(uint32_t, uint8_t*, std::size_t)> readMemoryMap;
    std::function<PokedexMemoryView()> getSystemRam;
    std::function<PokedexMemoryView()> getSaveRam;
    uint32_t scanIntervalFrames = 60;
    // GB headers do not identify the ROM language reliably. Only opt in after
    // the host has verified an English RAM layout; SaveRAM needs no opt-in.
    bool verifiedEnglishGbRam = false;
};

struct PokemonGameIdentity {
    bool supported = false;
    uint8_t generation = 0;
    uint8_t romRevision = 0;
    std::string gameCode;
    std::string gameTitle;
    uint64_t titleId = 0;
    bool japanese = false;
    bool englishRamLayout = false;
};

struct UniversalCaptureEvent {
    uint16_t nationalDexNumber = 0;
    bool isShiny = false;
    uint16_t metLocationId = 0;
    std::string metLocationName;
    std::string storageSource;
    std::string gameCode;
    std::string gameTitle;
    uint8_t generation = 0;
    uint8_t romRevision = 0;
    std::string instanceKey;
};

struct PokemonObservation {
    bool valid = false;
    bool isEgg = false;
    uint16_t nationalDexNumber = 0;
    bool isShiny = false;
    uint32_t personality = 0;
    uint32_t otId = 0;
    uint16_t metLocationId = 0;
    std::string metLocationName;
    std::string storageSource;
    std::string instanceKey;
};
struct PokemonSnapshot {
    bool valid = false;
    uint32_t trainerId = 0;
    uint64_t sequence = 0;
    std::vector<PokemonObservation> pokemon;
};

class IPokemonGameAdapter {
public:
    virtual ~IPokemonGameAdapter() = default;
    virtual PokemonSnapshot inspectSave(PokedexMemoryView) const = 0;
    virtual PokemonSnapshot inspectRam(const PokedexHostContext&) const { return {}; }
};

PokemonGameIdentity identifyPokemonGame(const PokedexHostContext&);
uint16_t pokemonCrc16(const uint8_t*, std::size_t, bool gen7 = false);
std::string pokemonInstanceKey(uint32_t identity, uint32_t otId, uint16_t species);
// Shared PK4/5 and PK6/7 codec. Encrypted stored form only; no guessed RAM scan.
PokemonObservation decodeStoredPokemon(PokedexMemoryView, uint8_t generation);

class PokedexCaptureSession {
public:
    using CaptureCallback = std::function<void(const UniversalCaptureEvent&)>;
    static std::unique_ptr<PokedexCaptureSession> createSession(PokedexHostContext, CaptureCallback);
    const PokemonGameIdentity& game() const { return game_; }
    bool isBaselineAnchored() const { return anchored_; }
    bool seedFromSaveBytes(PokedexMemoryView bytes);
    void markStartedWithoutValidSave();
    void seedFromCurrentSave();
    void doFrame();
    void onSessionFlushOrExit();
    void reset();
private:
    PokedexCaptureSession(PokedexHostContext, PokemonGameIdentity, std::unique_ptr<IPokemonGameAdapter>, CaptureCallback);
    void poll(bool seedOnly, bool flush);
    void observe(const PokemonSnapshot&, bool seedOnly, bool trustedSave, bool flush);
    PokedexHostContext context_;
    PokemonGameIdentity game_;
    std::unique_ptr<IPokemonGameAdapter> adapter_;
    CaptureCallback callback_;
    uint64_t frames_ = 0;
    bool anchored_ = false;
    bool startedWithoutValidSave_ = false;
    uint32_t trainer_ = 0;
    std::string pendingBaseline_;
    unsigned baselineScans_ = 0;
    std::string cached3dsPath_;
    uint64_t cached3dsSize_ = 0;
    int64_t cached3dsMtimeTicks_ = 0;
    bool hasCached3ds_ = false;
    std::unordered_set<std::string> seen_;
    std::unordered_map<std::string, unsigned> pending_;
};

namespace pokemon_detail {
inline uint16_t u16(const uint8_t* p) { return uint16_t(p[0] | (uint16_t(p[1]) << 8)); }
inline uint32_t u32(const uint8_t* p) { return uint32_t(u16(p)) | (uint32_t(u16(p + 2)) << 16); }
inline uint16_t be16(const uint8_t* p) { return uint16_t((uint16_t(p[0]) << 8) | p[1]); }
inline bool range(PokedexMemoryView v, std::size_t o, std::size_t n) { return v.data && o <= v.size && n <= v.size - o; }
inline bool newer(uint32_t a, uint32_t b) { return a != b && uint32_t(a - b) < 0x80000000u; }
bool read(const PokedexHostContext&, uint32_t, uint8_t*, std::size_t, uint32_t ramBase);
void append(PokemonSnapshot&, PokemonObservation, const char* source);
}
}} // namespace brum::pokedex
#endif
