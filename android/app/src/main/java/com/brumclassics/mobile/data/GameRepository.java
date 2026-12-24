package com.brumclassics.mobile.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

import com.brumclassics.mobile.model.Game;
import com.brumclassics.mobile.sync.SnapshotResilienceRules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

public final class GameRepository {
    private final SharedPreferences preferences;
    private List<Game> games = Collections.emptyList();
    private boolean synchronizedLibrary;

    public GameRepository(Context context) {
        preferences = context.getSharedPreferences("brum_mobile_demo", Context.MODE_PRIVATE);
    }

    public synchronized List<Game> all() { return new ArrayList<>(games); }

    public synchronized boolean isSynchronizedLibrary() { return synchronizedLibrary; }

    public synchronized int replaceFromSnapshot(String rawJson) throws Exception {
        JSONObject root = new JSONObject(rawJson);
        JSONArray input = root.optJSONArray("games");
        if (input == null) throw new IllegalArgumentException("A resposta do launcher não contém uma biblioteca válida.");
        boolean authoritativeEmpty = root.optBoolean("libraryAuthoritativeEmpty", false);
        if (SnapshotResilienceRules.shouldPreserveCachedLibrary(input.length(), synchronizedLibrary && !games.isEmpty(), authoritativeEmpty)) {
            throw new IllegalArgumentException(SnapshotResilienceRules.EMPTY_SNAPSHOT_PRESERVED_MESSAGE);
        }
        List<Game> synchronizedGames = new ArrayList<>();
        for (int index = 0; index < input.length(); index++) {
            JSONObject item = input.optJSONObject(index);
            if (item == null) continue;
            String id = item.optString("id", "").trim();
            String title = item.optString("title", "").trim();
            if (id.isEmpty() || title.isEmpty()) continue;
            boolean playtimeAvailable = item.optBoolean("playtimeAvailable", !item.isNull("playtimeMinutes"));
            boolean manualAchievementAllowed = item.optBoolean("manualAchievementAllowed", false);
            boolean achievementsAvailable = item.optBoolean("achievementsAvailable", !item.isNull("achievementsCollected") && !item.isNull("achievementsTotal"));
            int collected = achievementsAvailable ? Math.max(0, item.optInt("achievementsCollected", 0)) : 0;
            int total = achievementsAvailable ? Math.max(0, item.optInt("achievementsTotal", 0)) : 0;
            int progress = total > 0 ? Math.min(100, Math.round(collected * 100f / total)) : 0;
            int played = item.isNull("playtimeMinutes") ? 0 : Math.max(0, item.optInt("playtimeMinutes", 0));
            Game.Status status = total > 0 && collected >= total ? Game.Status.COMPLETED : played > 0 ? Game.Status.PLAYING : Game.Status.BACKLOG;
            List<Game.Achievement> achievements = new ArrayList<>();
            JSONArray achievementInput = item.optJSONArray("achievements");
            if (achievementInput != null) for (int achievementIndex = 0; achievementIndex < achievementInput.length(); achievementIndex++) {
                JSONObject achievement = achievementInput.optJSONObject(achievementIndex);
                if (achievement == null) continue;
                achievements.add(new Game.Achievement(
                    achievement.optString("id", ""), achievement.optString("title", "Conquista"),
                    achievement.optString("description", ""), achievement.optBoolean("unlocked", false),
                    achievement.optInt("points", 0), achievement.optString("unlockedAt", ""), achievement.optBoolean("manual", false),
                    achievement.optString("badgeUrl", "")
                ));
            }
            int hash = title.hashCode();
            float hue = Math.abs(hash % 360);
            int start = Color.HSVToColor(new float[]{hue, .62f, .34f});
            int end = Color.HSVToColor(new float[]{(hue + 38f) % 360f, .58f, .88f});
            String platform = displayPlatform(item.optString("platform", "PC"), item.optString("category", "modern"));
            String store = item.optString("store", "").trim();
            String genre = item.optString("genre", "").trim();
            if (genre.isEmpty()) genre = store.isEmpty() ? ("classic".equals(item.optString("category")) ? "Clássico" : "Jogo") : store.toUpperCase();
            JSONObject notes = item.optJSONObject("notes");
            if (notes == null) notes = new JSONObject();
            synchronizedGames.add(new Game(
                id, title, item.optString("description", "Dados sincronizados pelo launcher BRUMCLASSICS."), platform, genre,
                status, progress, played, played > 0 || !item.optString("lastPlayedAt", "").isEmpty(), start, end,
                item.optString("artworkPath", ""), item.optBoolean("installed", false), achievements,
                playtimeAvailable, achievementsAvailable,
                notes.optString("whereStopped", ""), notes.optString("objectives", ""),
                notes.optString("tips", ""), notes.optString("commands", ""),
                Math.max(0, notes.optInt("revision", 0)), notes.optString("updatedAt", ""),
                item.optBoolean("favorite", false), item.optBoolean("wantToPlay", false),
                Math.max(0, item.optInt("libraryStateRevision", 0)),
                item.optString("libraryStateUpdatedAt", ""), item.optString("lastPlayedAt", ""), item.optString("category", ""), manualAchievementAllowed
            ));
        }
        if (input.length() > 0 && synchronizedGames.isEmpty()) {
            throw new IllegalArgumentException("A resposta do launcher não contém jogos utilizáveis.");
        }
        games = synchronizedGames;
        synchronizedLibrary = true;
        return games.size();
    }

    private String displayPlatform(String raw, String category) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) return "classic".equals(category) ? "CLASSICS" : "PC";
        if ("pc".equalsIgnoreCase(value)) return "PC";
        return value.replace('_', ' ').toUpperCase();
    }

    public boolean isFavorite(String gameId) {
        return preferences.getStringSet("favorites", new HashSet<>()).contains(gameId);
    }

    public void toggleFavorite(String gameId) {
        Set<String> next = new HashSet<>(preferences.getStringSet("favorites", new HashSet<>()));
        if (!next.add(gameId)) next.remove(gameId);
        preferences.edit().putStringSet("favorites", next).apply();
    }
}
