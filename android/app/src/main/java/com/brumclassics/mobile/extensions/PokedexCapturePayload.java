package com.brumclassics.mobile.extensions;

import org.json.JSONObject;

/** Native capture wire v1 plus the historical six-field pipe transport. */
public final class PokedexCapturePayload {
    private PokedexCapturePayload() {}

    public static JSONObject parse(String raw) throws Exception {
        if (raw == null) throw new IllegalArgumentException("Captura ausente.");
        JSONObject event;
        if (raw.trim().startsWith("{")) {
            event = new JSONObject(raw);
            if (event.has("schemaVersion") && event.getInt("schemaVersion") != 1)
                throw new IllegalArgumentException("Versão de captura incompatível.");
            Object dex = event.get("nationalDexNumber");
            if (!(dex instanceof Number) || ((Number) dex).doubleValue() != event.getInt("nationalDexNumber"))
                throw new IllegalArgumentException("Espécie inválida.");
            if (event.has("isShiny") && !(event.get("isShiny") instanceof Boolean))
                throw new IllegalArgumentException("Categoria inválida.");
        } else {
            String[] fields = raw.split("\\|", -1);
            if (fields.length != 6 || !fields[0].matches("[0-9]{1,3}")
                    || !("0".equals(fields[1]) || "1".equals(fields[1])) || !fields[5].matches("[0-9]{1,3}"))
                throw new IllegalArgumentException("Captura legada inválida.");
            event = new JSONObject();
            event.put("schemaVersion", 1);
            event.put("nationalDexNumber", Integer.parseInt(fields[0]));
            event.put("isShiny", "1".equals(fields[1]));
            event.put("captureLocation", fields[2]);
            event.put("storageSource", fields[3]);
            event.put("gameCode", fields[4]);
            event.put("romRevision", Integer.parseInt(fields[5]));
        }
        int dex = event.getInt("nationalDexNumber");
        if (dex < 1 || dex > 809) throw new IllegalArgumentException("Espécie inválida.");
        return event;
    }
}
