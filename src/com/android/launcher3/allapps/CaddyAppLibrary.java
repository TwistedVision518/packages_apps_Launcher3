package com.android.launcher3.allapps;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.android.launcher3.LauncherPrefs;
import com.android.launcher3.R;
import com.android.launcher3.model.data.AppInfo;
import com.android.launcher3.pm.UserCache;
import com.android.launcher3.util.AppsListUtils;
import com.android.launcher3.util.LabelComparator;
import com.android.launcher3.util.PackageUserKey;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class CaddyAppLibrary {
    public static final int FAVORITE_COUNT = 4;
    public static final int FAVORITE_MAX_COUNT = 8;
    public static final String FAVORITES_ID = "builtin:favorites";
    private static final String BUILTIN_PREFIX = "builtin:";
    private static final String CUSTOM_PREFIX = "custom:";

    private static final String KEY_DEFAULT_SHAPE = "default_shape";
    private static final String KEY_CARDS = "cards";
    private static final String KEY_ID = "id";
    private static final String KEY_TITLE = "title";
    private static final String KEY_SIZE = "size";
    private static final String KEY_SHAPE = "shape";
    private static final String KEY_CUSTOM = "custom";
    private static final String KEY_HIDDEN = "hidden";
    private static final String KEY_APPS = "apps";

    private CaddyAppLibrary() { }

    public enum CardSize {
        COMPACT_2X2("2x2", 1, 2, 2, R.string.caddy_size_2x2),
        WIDE_4X1("4x1", 2, 4, 1, R.string.caddy_size_4x1),
        WIDE_4X2("4x2", 2, 4, 2, R.string.caddy_size_4x2);

        public final String key;
        public final int spanCols;
        public final int iconCols;
        public final int iconRows;
        @StringRes public final int labelRes;

        CardSize(String key, int spanCols, int iconCols, int iconRows, @StringRes int labelRes) {
            this.key = key;
            this.spanCols = spanCols;
            this.iconCols = iconCols;
            this.iconRows = iconRows;
            this.labelRes = labelRes;
        }

        public boolean isWide() {
            return spanCols == 2;
        }

        public int maxDirectIcons() {
            return iconCols * iconRows;
        }

        public static CardSize fromKey(@Nullable String key, CardSize fallback) {
            if (key != null) {
                for (CardSize size : values()) {
                    if (size.key.equals(key)) {
                        return size;
                    }
                }
            }
            return fallback;
        }
    }

    public enum CardShape {
        ROUNDED("rounded", R.string.caddy_shape_rounded),
        SQUIRCLE("squircle", R.string.caddy_shape_squircle),
        SOFT("soft", R.string.caddy_shape_soft),
        PILL("pill", R.string.caddy_shape_pill);

        public final String key;
        @StringRes public final int labelRes;

        CardShape(String key, @StringRes int labelRes) {
            this.key = key;
            this.labelRes = labelRes;
        }

        public CardShape next() {
            CardShape[] all = values();
            return all[(ordinal() + 1) % all.length];
        }

        @Nullable
        public static CardShape fromKeyNullable(@Nullable String key) {
            if (key == null || key.isEmpty()) {
                return null;
            }
            for (CardShape shape : values()) {
                if (shape.key.equals(key)) {
                    return shape;
                }
            }
            return null;
        }

        public static CardShape fromKey(@Nullable String key, CardShape fallback) {
            CardShape parsed = fromKeyNullable(key);
            return parsed != null ? parsed : fallback;
        }
    }

    public static final class Category {
        public final String id;
        public final String title;
        public final List<AppInfo> apps;
        public final CardSize size;
        public final CardShape resolvedShape;
        @Nullable public final CardShape customShape;
        public final boolean custom;
        public final boolean isFavorites;
        public final boolean hasCustomApps;

        Category(String id, String title, List<AppInfo> apps, CardSize size,
                CardShape resolvedShape, @Nullable CardShape customShape,
                boolean custom, boolean isFavorites, boolean hasCustomApps) {
            this.id = id;
            this.title = title;
            this.apps = List.copyOf(apps);
            this.size = size;
            this.resolvedShape = resolvedShape;
            this.customShape = customShape;
            this.custom = custom;
            this.isFavorites = isFavorites;
            this.hasCustomApps = hasCustomApps;
        }

        Category(String title, List<AppInfo> apps) {
            this(BUILTIN_PREFIX + title, title, apps, CardSize.COMPACT_2X2,
                    CardShape.ROUNDED, null, false, false, false);
        }
    }

    private static final class CardSpec {
        final String id;
        @Nullable String title;
        CardSize size;
        @Nullable CardShape shape;
        boolean custom;
        boolean hidden;
        @Nullable List<String> appKeys;

        CardSpec(String id, @Nullable String title, CardSize size, @Nullable CardShape shape,
                boolean custom, boolean hidden, @Nullable List<String> appKeys) {
            this.id = id;
            this.title = title;
            this.size = size;
            this.shape = shape;
            this.custom = custom;
            this.hidden = hidden;
            this.appKeys = appKeys;
        }

        JSONObject toJson() throws JSONException {
            JSONObject obj = new JSONObject();
            obj.put(KEY_ID, id);
            if (title != null) obj.put(KEY_TITLE, title);
            obj.put(KEY_SIZE, size.key);
            if (shape != null) obj.put(KEY_SHAPE, shape.key);
            obj.put(KEY_CUSTOM, custom);
            obj.put(KEY_HIDDEN, hidden);
            if (appKeys != null) {
                obj.put(KEY_APPS, new JSONArray(appKeys));
            }
            return obj;
        }

        static CardSpec fromJson(JSONObject obj) {
            String id = obj.optString(KEY_ID, "");
            String title = obj.has(KEY_TITLE) && !obj.isNull(KEY_TITLE)
                    ? obj.optString(KEY_TITLE) : null;
            CardSize defaultSize = FAVORITES_ID.equals(id)
                    ? CardSize.WIDE_4X1 : CardSize.COMPACT_2X2;
            CardSize size = CardSize.fromKey(obj.optString(KEY_SIZE, null), defaultSize);
            CardShape shape = CardShape.fromKeyNullable(obj.optString(KEY_SHAPE, null));
            boolean custom = obj.optBoolean(KEY_CUSTOM, id.startsWith(CUSTOM_PREFIX));
            boolean hidden = obj.optBoolean(KEY_HIDDEN, false);
            List<String> appKeys = null;
            if (obj.has(KEY_APPS) && !obj.isNull(KEY_APPS)) {
                JSONArray arr = obj.optJSONArray(KEY_APPS);
                if (arr != null) {
                    appKeys = new ArrayList<>(arr.length());
                    for (int i = 0; i < arr.length(); i++) {
                        String key = arr.optString(i, "");
                        if (!key.isEmpty()) {
                            appKeys.add(key);
                        }
                    }
                }
            }
            return new CardSpec(id, title, size, shape, custom, hidden, appKeys);
        }
    }

    private static final class LayoutConfig {
        CardShape defaultShape = CardShape.SQUIRCLE;
        final List<CardSpec> specs = new ArrayList<>();
    }

    public static List<Category> categories(Context context, List<AppInfo> apps) {
        return cards(context, apps, Map.of(), false);
    }

    public static List<Category> cards(Context context, List<AppInfo> apps,
            Map<PackageUserKey, Double> scores) {
        return cards(context, apps, scores, true);
    }

    private static List<Category> cards(Context context, List<AppInfo> apps,
            Map<PackageUserKey, Double> scores, boolean includeFavorites) {
        if (apps == null || apps.isEmpty()) {
            return List.of();
        }
        LayoutConfig config = readLayoutConfig(context, apps);
        Map<String, AppInfo> appsByKey = new HashMap<>(apps.size());
        for (AppInfo app : apps) {
            appsByKey.put(appKey(context, app), app);
        }

        LinkedHashMap<String, List<AppInfo>> autoCategories = buildAutoCategories(context, apps);
        Map<String, CardSpec> specsById = new LinkedHashMap<>();
        for (CardSpec spec : config.specs) {
            if (!spec.id.isEmpty()) {
                specsById.put(spec.id, spec);
            }
        }

        List<Category> result = new ArrayList<>();
        Set<String> emitted = new HashSet<>();

        // If user has no saved Favorites entry yet, place it at top by default
        if (includeFavorites && !specsById.containsKey(FAVORITES_ID)) {
            CardSize favSize = CardSize.WIDE_4X1;
            int count = favSize == CardSize.WIDE_4X2 ? FAVORITE_MAX_COUNT : FAVORITE_COUNT;
            List<AppInfo> favApps = suggestions(context, apps, scores, count);
            result.add(new Category(
                    FAVORITES_ID,
                    context.getString(R.string.caddy_favorites),
                    favApps,
                    favSize,
                    config.defaultShape,
                    null,
                    false,
                    true,
                    false));
            emitted.add(FAVORITES_ID);
        }

        // First emit all persisted specs in user-chosen order
        for (CardSpec spec : specsById.values()) {
            emitted.add(spec.id);
            if (spec.hidden) {
                continue;
            }
            CardShape resolvedShape = spec.shape != null ? spec.shape : config.defaultShape;
            if (FAVORITES_ID.equals(spec.id)) {
                if (!includeFavorites) continue;
                int count = spec.size == CardSize.WIDE_4X2 ? FAVORITE_MAX_COUNT : FAVORITE_COUNT;
                List<AppInfo> favApps = suggestions(context, apps, scores, count);
                String title = spec.title != null && !spec.title.isEmpty()
                        ? spec.title : context.getString(R.string.caddy_favorites);
                result.add(new Category(
                        spec.id,
                        title,
                        favApps,
                        spec.size,
                        resolvedShape,
                        spec.shape,
                        false,
                        true,
                        false));
            } else if (spec.custom || spec.appKeys != null) {
                List<AppInfo> resolvedApps = resolveApps(spec.appKeys, appsByKey);
                if (resolvedApps.isEmpty() && !spec.custom) {
                    continue;
                }
                String title = spec.title != null && !spec.title.isEmpty()
                        ? spec.title : stripBuiltinPrefix(spec.id);
                result.add(new Category(
                        spec.id,
                        title,
                        resolvedApps,
                        spec.size,
                        resolvedShape,
                        spec.shape,
                        spec.custom,
                        false,
                        true));
            } else {
                String autoKey = stripBuiltinPrefix(spec.id);
                List<AppInfo> autoApps = autoCategories.get(autoKey);
                if (autoApps == null || autoApps.isEmpty()) {
                    continue;
                }
                String title = spec.title != null && !spec.title.isEmpty() ? spec.title : autoKey;
                result.add(new Category(
                        spec.id,
                        title,
                        autoApps,
                        spec.size,
                        resolvedShape,
                        spec.shape,
                        false,
                        false,
                        false));
            }
        }

        // Append any newly discovered auto categories not yet persisted
        for (Map.Entry<String, List<AppInfo>> entry : autoCategories.entrySet()) {
            String id = BUILTIN_PREFIX + entry.getKey();
            if (emitted.contains(id) || entry.getValue().isEmpty()) {
                continue;
            }
            result.add(new Category(
                    id,
                    entry.getKey(),
                    entry.getValue(),
                    CardSize.COMPACT_2X2,
                    config.defaultShape,
                    null,
                    false,
                    false,
                    false));
        }

        return result;
    }

    private static LinkedHashMap<String, List<AppInfo>> buildAutoCategories(
            Context context, List<AppInfo> apps) {
        LinkedHashMap<String, List<AppInfo>> ordered = new LinkedHashMap<>();
        Map<String, List<AppInfo>> categories = AppsListUtils.categorizeApps(context, apps);
        int[] order = {R.string.social_category_label, R.string.caddy_games,
                R.string.caddy_utilities, R.string.caddy_entertainment, R.string.caddy_lifestyle,
                R.string.caddy_finance, R.string.productivity_category_label,
                R.string.caddy_multimedia, R.string.news_category_label, R.string.caddy_travel,
                R.string.caddy_shopping, R.string.caddy_health, R.string.caddy_education,
                R.string.caddy_business};
        for (int label : order) {
            String title = context.getString(label);
            List<AppInfo> categoryApps = categories.remove(title);
            if (categoryApps != null && !categoryApps.isEmpty()) {
                ordered.put(title, categoryApps);
            }
        }
        for (Map.Entry<String, List<AppInfo>> entry : categories.entrySet()) {
            if (!entry.getValue().isEmpty()) {
                ordered.put(entry.getKey(), entry.getValue());
            }
        }
        return ordered;
    }

    private static List<AppInfo> resolveApps(@Nullable List<String> keys,
            Map<String, AppInfo> appsByKey) {
        if (keys == null || keys.isEmpty()) {
            return List.of();
        }
        List<AppInfo> resolved = new ArrayList<>(keys.size());
        Set<String> seen = new HashSet<>();
        for (String key : keys) {
            if (seen.add(key)) {
                AppInfo app = appsByKey.get(key);
                if (app != null) {
                    resolved.add(app);
                }
            }
        }
        return resolved;
    }

    private static String stripBuiltinPrefix(String id) {
        return id.startsWith(BUILTIN_PREFIX) ? id.substring(BUILTIN_PREFIX.length()) : id;
    }

    public static CardShape getDefaultShape(Context context, List<AppInfo> apps) {
        if (apps == null || apps.isEmpty()) {
            return CardShape.SQUIRCLE;
        }
        return readLayoutConfig(context, apps).defaultShape;
    }

    public static void setDefaultShape(Context context, List<AppInfo> apps, CardShape shape) {
        if (apps == null || apps.isEmpty()) {
            return;
        }
        LayoutConfig config = readLayoutConfig(context, apps);
        config.defaultShape = shape;
        writeLayoutConfig(context, apps, config);
    }

    public static void setCardSize(Context context, List<AppInfo> apps, String cardId,
            CardSize size) {
        if (apps == null || apps.isEmpty()) {
            return;
        }
        LayoutConfig config = ensureMaterializedConfig(context, apps);
        for (CardSpec spec : config.specs) {
            if (spec.id.equals(cardId)) {
                spec.size = size;
                writeLayoutConfig(context, apps, config);
                return;
            }
        }
    }

    public static void setCardOrder(Context context, List<AppInfo> apps, List<String> orderedIds) {
        if (apps == null || apps.isEmpty() || orderedIds.isEmpty()) {
            return;
        }
        LayoutConfig config = ensureMaterializedConfig(context, apps);
        Map<String, CardSpec> byId = new LinkedHashMap<>();
        for (CardSpec spec : config.specs) {
            byId.put(spec.id, spec);
        }
        List<CardSpec> reordered = new ArrayList<>(config.specs.size());
        for (String id : orderedIds) {
            CardSpec spec = byId.remove(id);
            if (spec != null) {
                reordered.add(spec);
            }
        }
        reordered.addAll(byId.values());
        config.specs.clear();
        config.specs.addAll(reordered);
        writeLayoutConfig(context, apps, config);
    }

    public static void removeCard(Context context, List<AppInfo> apps, String cardId) {
        if (apps == null || apps.isEmpty()) {
            return;
        }
        LayoutConfig config = ensureMaterializedConfig(context, apps);
        for (int i = 0; i < config.specs.size(); i++) {
            CardSpec spec = config.specs.get(i);
            if (spec.id.equals(cardId)) {
                if (spec.custom) {
                    config.specs.remove(i);
                } else {
                    spec.hidden = true;
                }
                writeLayoutConfig(context, apps, config);
                return;
            }
        }
    }

    public static String saveCategory(Context context, List<AppInfo> apps,
            @Nullable String existingId, String title, Set<String> appKeys,
            CardSize size, @Nullable CardShape shape) {
        LayoutConfig config = ensureMaterializedConfig(context, apps);
        String cleanTitle = title.trim();
        List<String> keysList = new ArrayList<>(appKeys);
        if (existingId != null) {
            for (CardSpec spec : config.specs) {
                if (spec.id.equals(existingId)) {
                    spec.title = cleanTitle;
                    spec.size = size;
                    spec.shape = shape;
                    spec.hidden = false;
                    if (!FAVORITES_ID.equals(existingId)) {
                        spec.appKeys = keysList;
                    }
                    writeLayoutConfig(context, apps, config);
                    return existingId;
                }
            }
        }
        String newId = CUSTOM_PREFIX + UUID.randomUUID().toString();
        CardSpec created = new CardSpec(newId, cleanTitle, size, shape, true, false, keysList);
        // Place new custom category right after Favorites if present, else at top
        int insertIndex = (!config.specs.isEmpty()
                && FAVORITES_ID.equals(config.specs.get(0).id)) ? 1 : 0;
        config.specs.add(insertIndex, created);
        writeLayoutConfig(context, apps, config);
        return newId;
    }

    public static void resetLayout(Context context, List<AppInfo> apps) {
        if (apps == null || apps.isEmpty()) {
            return;
        }
        JSONObject root = readLayoutRoot(context);
        root.remove(profileKey(context, apps));
        LauncherPrefs.getPrefs(context).edit()
                .putString(LauncherPrefs.CADDY_LAYOUT.getSharedPrefKey(), root.toString()).apply();
    }

    private static LayoutConfig ensureMaterializedConfig(Context context, List<AppInfo> apps) {
        LayoutConfig config = readLayoutConfig(context, apps);
        Set<String> existingIds = new HashSet<>();
        for (CardSpec spec : config.specs) {
            existingIds.add(spec.id);
        }
        if (!existingIds.contains(FAVORITES_ID)) {
            config.specs.add(0, new CardSpec(FAVORITES_ID, null, CardSize.WIDE_4X1,
                    null, false, false, null));
            existingIds.add(FAVORITES_ID);
        }
        LinkedHashMap<String, List<AppInfo>> autoCategories = buildAutoCategories(context, apps);
        for (String autoTitle : autoCategories.keySet()) {
            String id = BUILTIN_PREFIX + autoTitle;
            if (!existingIds.contains(id)) {
                config.specs.add(new CardSpec(id, null, CardSize.COMPACT_2X2,
                        null, false, false, null));
                existingIds.add(id);
            }
        }
        return config;
    }

    private static JSONObject readLayoutRoot(Context context) {
        try {
            return new JSONObject(LauncherPrefs.CADDY_LAYOUT.get(context));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private static LayoutConfig readLayoutConfig(Context context, List<AppInfo> apps) {
        LayoutConfig config = new LayoutConfig();
        JSONObject profile = readLayoutRoot(context).optJSONObject(profileKey(context, apps));
        if (profile == null) {
            return config;
        }
        config.defaultShape = CardShape.fromKey(
                profile.optString(KEY_DEFAULT_SHAPE, null), CardShape.SQUIRCLE);
        JSONArray cards = profile.optJSONArray(KEY_CARDS);
        if (cards != null) {
            for (int i = 0; i < cards.length(); i++) {
                JSONObject item = cards.optJSONObject(i);
                if (item != null) {
                    CardSpec spec = CardSpec.fromJson(item);
                    if (!spec.id.isEmpty()) {
                        config.specs.add(spec);
                    }
                }
            }
        }
        return config;
    }

    private static void writeLayoutConfig(Context context, List<AppInfo> apps,
            LayoutConfig config) {
        JSONObject root = readLayoutRoot(context);
        try {
            JSONObject profile = new JSONObject();
            profile.put(KEY_DEFAULT_SHAPE, config.defaultShape.key);
            JSONArray cards = new JSONArray();
            for (CardSpec spec : config.specs) {
                cards.put(spec.toJson());
            }
            profile.put(KEY_CARDS, cards);
            root.put(profileKey(context, apps), profile);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        LauncherPrefs.getPrefs(context).edit()
                .putString(LauncherPrefs.CADDY_LAYOUT.getSharedPrefKey(), root.toString()).apply();
    }

    public static String appKey(Context context, AppInfo app) {
        return app.componentName.flattenToString() + "#"
                + UserCache.INSTANCE.get(context).getSerialNumberForUser(app.user);
    }

    private static String profileKey(Context context, List<AppInfo> apps) {
        UserCache users = UserCache.INSTANCE.get(context);
        android.os.UserHandle user = users.getUserInfo(apps.get(0).user).isWork()
                ? apps.get(0).user : android.os.Process.myUserHandle();
        return Long.toString(users.getSerialNumberForUser(user));
    }

    private static JSONObject readFavorites(Context context) {
        try {
            return new JSONObject(LauncherPrefs.CADDY_FAVORITES.get(context));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    public static Set<String> favorites(Context context, List<AppInfo> apps) {
        return favorites(context, apps, FAVORITE_MAX_COUNT);
    }

    public static Set<String> favorites(Context context, List<AppInfo> apps, int limit) {
        Set<String> result = new LinkedHashSet<>();
        if (apps.isEmpty()) {
            return result;
        }
        Set<String> available = new HashSet<>();
        for (AppInfo app : apps) {
            available.add(appKey(context, app));
        }
        JSONArray saved = readFavorites(context).optJSONArray(profileKey(context, apps));
        if (saved != null) {
            for (int i = 0; i < saved.length() && result.size() < limit; i++) {
                String key = saved.optString(i);
                if (available.contains(key)) {
                    result.add(key);
                }
            }
        }
        return result;
    }

    public static void saveFavorites(Context context, List<AppInfo> apps, Set<String> keys) {
        if (apps.isEmpty()) {
            return;
        }
        JSONObject saved = readFavorites(context);
        try {
            saved.put(profileKey(context, apps), new JSONArray(new ArrayList<>(keys)));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        LauncherPrefs.getPrefs(context).edit()
                .putString(LauncherPrefs.CADDY_FAVORITES.getSharedPrefKey(), saved.toString()).apply();
    }

    public static List<AppInfo> suggestions(Context context, List<AppInfo> apps,
            Map<PackageUserKey, Double> scores) {
        return suggestions(context, apps, scores, FAVORITE_COUNT);
    }

    public static List<AppInfo> suggestions(Context context, List<AppInfo> apps,
            Map<PackageUserKey, Double> scores, int count) {
        return rankSuggestions(apps, favorites(context, apps, count), scores,
                app -> appKey(context, app), count);
    }

    static List<AppInfo> rankSuggestions(List<AppInfo> apps, Set<String> favorites,
            Map<PackageUserKey, Double> scores,
            java.util.function.Function<AppInfo, String> keyForApp) {
        return rankSuggestions(apps, favorites, scores, keyForApp, FAVORITE_COUNT);
    }

    static List<AppInfo> rankSuggestions(List<AppInfo> apps, Set<String> favorites,
            Map<PackageUserKey, Double> scores,
            java.util.function.Function<AppInfo, String> keyForApp, int limit) {
        List<AppInfo> result = new ArrayList<>();
        Set<PackageUserKey> selectedPackages = new HashSet<>();
        for (String key : favorites) {
            for (AppInfo app : apps) {
                if (result.size() == limit) return List.copyOf(result);
                if (key.equals(keyForApp.apply(app))) {
                    result.add(app);
                    selectedPackages.add(PackageUserKey.fromItemInfo(app));
                    break;
                }
            }
        }
        List<AppInfo> ranked = new ArrayList<>(apps);
        LabelComparator labels = new LabelComparator();
        ranked.sort((a, b) -> {
            int order = Double.compare(scores.getOrDefault(PackageUserKey.fromItemInfo(b), 0d),
                    scores.getOrDefault(PackageUserKey.fromItemInfo(a), 0d));
            if (order != 0) return order;
            order = labels.compare(sortingTitle(a), sortingTitle(b));
            return order != 0 ? order : keyForApp.apply(a).compareTo(keyForApp.apply(b));
        });
        for (AppInfo app : ranked) {
            if (result.size() == limit) {
                break;
            }
            if (selectedPackages.add(PackageUserKey.fromItemInfo(app))) {
                result.add(app);
            }
        }
        return List.copyOf(result);
    }

    private static String sortingTitle(AppInfo app) {
        CharSequence title = app.appTitle != null && app.appTitle.length() > 0
                ? app.appTitle : app.title;
        return title == null ? "" : title.toString();
    }
}
