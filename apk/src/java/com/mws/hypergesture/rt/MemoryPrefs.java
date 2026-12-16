package com.mws.hypergesture.rt;

import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 只读内存 SharedPreferences：把 ContentProvider 返回的 Bundle 包成 {@link Prefs} 认识的样子，
 * 让 hook 与设置页共用同一套 getter、默认值与派生判断。
 */
public final class MemoryPrefs implements SharedPreferences {

    private final Map<String, Object> map;

    public MemoryPrefs(Map<String, Object> source) {
        this.map = source == null ? new HashMap<String, Object>()
                : Collections.unmodifiableMap(new HashMap<String, Object>(source));
    }

    @Override
    public Map<String, ?> getAll() {
        return map;
    }

    @Override
    public String getString(String key, String defValue) {
        Object v = map.get(key);
        return v instanceof String ? (String) v : defValue;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Set<String> getStringSet(String key, Set<String> defValues) {
        Object v = map.get(key);
        return v instanceof Set ? (Set<String>) v : defValues;
    }

    @Override
    public int getInt(String key, int defValue) {
        Object v = map.get(key);
        return v instanceof Integer ? ((Integer) v).intValue() : defValue;
    }

    @Override
    public long getLong(String key, long defValue) {
        Object v = map.get(key);
        return v instanceof Long ? ((Long) v).longValue() : defValue;
    }

    @Override
    public float getFloat(String key, float defValue) {
        Object v = map.get(key);
        return v instanceof Float ? ((Float) v).floatValue() : defValue;
    }

    @Override
    public boolean getBoolean(String key, boolean defValue) {
        Object v = map.get(key);
        return v instanceof Boolean ? ((Boolean) v).booleanValue() : defValue;
    }

    @Override
    public boolean contains(String key) {
        return map.containsKey(key);
    }

    @Override
    public Editor edit() {
        throw new UnsupportedOperationException("HyperGesture 配置在注入进程里只读");
    }

    @Override
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
    }

    @Override
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
    }
}
