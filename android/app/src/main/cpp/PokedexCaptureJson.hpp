#pragma once

#include <string>

namespace brum {
inline std::string pokedexJsonString(const std::string &value) {
    std::string out = "\"";
    const char hex[] = "0123456789abcdef";
    for (unsigned char c : value) {
        if (c == '"' || c == '\\') { out += '\\'; out += static_cast<char>(c); }
        else if (c < 0x20) {
            out += "\\u00"; out += hex[c >> 4]; out += hex[c & 15];
        } else out += static_cast<char>(c);
    }
    return out + '"';
}

// Android JNI wire v1. Kept separate from the runtime so the emitted bytes can
// be round-tripped through the actual Java consumer without a device.
template <typename Capture>
std::string pokedexCaptureJson(const Capture &ev, const std::string &gameTitle) {
    return "{\"schemaVersion\":1,\"nationalDexNumber\":" + std::to_string(ev.nationalDexNumber)
        + ",\"isShiny\":" + (ev.isShiny ? "true" : "false")
        + ",\"captureLocation\":" + pokedexJsonString(ev.metLocationName)
        + ",\"storageSource\":" + pokedexJsonString(ev.storageSource)
        + ",\"gameCode\":" + pokedexJsonString(ev.gameCode)
        + ",\"romRevision\":" + std::to_string(ev.romRevision)
        + ",\"gameTitle\":" + pokedexJsonString(gameTitle) + "}";
}
}
