/*
 * Zed Attack Proxy (ZAP) and its related class files.
 *
 * ZAP is an HTTP/HTTPS proxy for assessing web application security.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.zaproxy.zap.extension.neonmarker;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

class NeonmarkerColorService {

    private static final Logger LOGGER = LogManager.getLogger(NeonmarkerColorService.class);

    static final Color PLACEHOLDER = new Color(0, 0, 0, 0);

    static final String SETTING_ARBITRARY_LAYER = "layer.arbitrary";
    static final String SETTING_TAG_LAYER = "layer.tags";

    private static List<Color> palette;

    private final ArrayList<ColorMapping> colorRules = new ArrayList<>();
    private final Map<Integer, Color> historyColors = new HashMap<>();
    private final Predicate<String> tagValidator;
    private final Runnable onChange;
    private NeonmarkerStore persistentStore = NeonmarkerStore.NONE;

    /** Where changes are written, {@code NONE} while the state isn't known to match the store. */
    private NeonmarkerStore store = NeonmarkerStore.NONE;

    private boolean arbitraryLayerEnabled = true;
    private boolean tagLayerEnabled = true;

    NeonmarkerColorService(Predicate<String> tagValidator, Runnable onChange) {
        this.tagValidator = tagValidator;
        this.onChange = onChange;
    }

    void setStore(NeonmarkerStore store) {
        this.persistentStore = store;
        this.store = store;
    }

    /** Stops writing to the store until the next successful {@link #reload()}. */
    void suspendStore() {
        store = NeonmarkerStore.NONE;
    }

    /** Replaces all state with the store's contents, without writing back. */
    void reload() {
        suspendStore();
        List<ColorMapping> rules = List.of();
        Map<Integer, Color> colors = Map.of();
        Map<String, String> settings = Map.of();
        try {
            rules = persistentStore.loadRules();
            colors = persistentStore.loadHistoryColors();
            settings = persistentStore.loadSettings();
            store = persistentStore;
        } catch (RuntimeException e) {
            LOGGER.warn("Failed to load Neonmarker data, changes will not be saved:", e);
        }
        colorRules.clear();
        colorRules.addAll(rules);
        if (colorRules.isEmpty()) {
            colorRules.add(new ColorMapping());
        }
        for (ColorMapping rule : colorRules) {
            if (!getPalette().contains(rule.getColor())) {
                addToPalette(rule.getColor());
            }
        }
        historyColors.clear();
        historyColors.putAll(colors);
        arbitraryLayerEnabled = !"false".equals(settings.get(SETTING_ARBITRARY_LAYER));
        tagLayerEnabled = !"false".equals(settings.get(SETTING_TAG_LAYER));
        onChange.run();
    }

    static List<Color> getPalette() {
        if (palette == null) {
            palette = new ArrayList<>(17);
            palette.addAll(
                    List.of(
                            // RAINBOW HACKER THEME
                            new Color(0xff8080),
                            new Color(0xffc080),
                            new Color(0xffff80),
                            new Color(0xc0ff80),
                            new Color(0x80ff80),
                            new Color(0x80ffc0),
                            new Color(0x80ffff),
                            new Color(0x80c0ff),
                            new Color(0x8080ff),
                            new Color(0xc080ff),
                            new Color(0xff80ff),
                            new Color(0xff80c0),
                            // CORPORATE EDITION
                            new Color(0xe0ffff),
                            new Color(0xa8c0c0),
                            new Color(0x708080),
                            new Color(0x384040),
                            // Placeholder
                            PLACEHOLDER));
        }
        return palette;
    }

    static void addToPalette(Color addColor) {
        getPalette().add(addColor);
    }

    List<ColorMapping> getColorRules() {
        return Collections.unmodifiableList(colorRules);
    }

    boolean isArbitraryLayerEnabled() {
        return arbitraryLayerEnabled;
    }

    void setArbitraryLayerEnabled(boolean enabled) {
        if (arbitraryLayerEnabled == enabled) {
            return;
        }
        arbitraryLayerEnabled = enabled;
        store.saveSetting(SETTING_ARBITRARY_LAYER, Boolean.toString(enabled));
        onChange.run();
    }

    boolean isTagLayerEnabled() {
        return tagLayerEnabled;
    }

    void setTagLayerEnabled(boolean enabled) {
        if (tagLayerEnabled == enabled) {
            return;
        }
        tagLayerEnabled = enabled;
        store.saveSetting(SETTING_TAG_LAYER, Boolean.toString(enabled));
        onChange.run();
    }

    void setHistoryColors(Collection<Integer> historyIds, Color color) {
        if (color == null || historyIds == null || historyIds.isEmpty()) {
            return;
        }
        for (Integer historyId : historyIds) {
            historyColors.put(historyId, color);
        }
        store.putHistoryColors(historyIds, color);
        onChange.run();
    }

    void clearHistoryColors(Collection<Integer> historyIds) {
        if (historyIds == null || historyIds.isEmpty()) {
            return;
        }
        List<Integer> removed = new ArrayList<>();
        for (Integer historyId : historyIds) {
            if (historyColors.remove(historyId) != null) {
                removed.add(historyId);
            }
        }
        if (!removed.isEmpty()) {
            store.deleteHistoryColors(removed);
            onChange.run();
        }
    }

    /** Drops a history colour without notifying listeners (e.g. history row already gone). */
    void dropHistoryColor(int historyId) {
        if (historyColors.remove(historyId) != null) {
            store.deleteHistoryColors(List.of(historyId));
        }
    }

    void setRuleEnabled(ColorMapping rule, boolean enabled) {
        rule.setEnabled(enabled);
        store.saveRules(colorRules);
    }

    void setRuleColor(ColorMapping rule, Color color) {
        rule.setColor(color);
        store.saveRules(colorRules);
    }

    void setRuleTag(ColorMapping rule, String tag) {
        rule.setTag(tag);
        store.saveRules(colorRules);
    }

    private void rulesChanged() {
        store.saveRules(colorRules);
        onChange.run();
    }

    void addEmptyRule() {
        colorRules.add(new ColorMapping());
        rulesChanged();
    }

    void clearRules() {
        colorRules.clear();
        colorRules.add(new ColorMapping());
        rulesChanged();
    }

    void swapRules(int ruleIndex, boolean up) {
        int other = up ? ruleIndex - 1 : ruleIndex + 1;
        if (ruleIndex < 0
                || ruleIndex >= colorRules.size()
                || other < 0
                || other >= colorRules.size()) {
            return;
        }
        Collections.swap(colorRules, ruleIndex, other);
        rulesChanged();
    }

    void moveRuleToTop(int ruleIndex) {
        if (ruleIndex <= 0 || ruleIndex >= colorRules.size()) {
            return;
        }
        ColorMapping rule = colorRules.remove(ruleIndex);
        colorRules.add(0, rule);
        rulesChanged();
    }

    void moveRuleToBottom(int ruleIndex) {
        int lastIndex = colorRules.size() - 1;
        if (ruleIndex < 0 || ruleIndex >= lastIndex) {
            return;
        }
        ColorMapping rule = colorRules.remove(ruleIndex);
        colorRules.add(rule);
        rulesChanged();
    }

    void removeRule(int ruleIndex) {
        if (ruleIndex < 0 || ruleIndex >= colorRules.size()) {
            return;
        }
        colorRules.remove(ruleIndex);
        if (colorRules.isEmpty()) {
            colorRules.add(new ColorMapping());
        }
        rulesChanged();
    }

    void removeRulesWithTags(Collection<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return;
        }
        boolean removed =
                colorRules.removeIf(rule -> rule.getTag() != null && tags.contains(rule.getTag()));
        if (!removed) {
            return;
        }
        ensureNonEmptyAndNotify();
    }

    void removeOrphanNeonRules(Predicate<String> isNeonTag, Collection<String> existingTags) {
        if (isNeonTag == null || existingTags == null) {
            return;
        }
        boolean removed =
                colorRules.removeIf(
                        rule -> {
                            String tag = rule.getTag();
                            return tag != null
                                    && isNeonTag.test(tag)
                                    && !existingTags.contains(tag);
                        });
        if (!removed) {
            return;
        }
        ensureNonEmptyAndNotify();
    }

    private void ensureNonEmptyAndNotify() {
        if (colorRules.isEmpty()) {
            colorRules.add(new ColorMapping());
        }
        rulesChanged();
    }

    boolean addColorMapping(String tag, int color) {
        if (tag == null || tag.isBlank()) {
            LOGGER.debug("addColorMapping rejected: tag null or blank (color={})", color);
            return false;
        }
        if (!tagValidator.test(tag)) {
            LOGGER.debug("addColorMapping rejected: unknown tag \"{}\" (color={})", tag, color);
            return false;
        }
        Color newColor = new Color(color);
        ColorMapping newMapping = new ColorMapping(tag, newColor);
        if (colorRules.contains(newMapping)) {
            return true;
        }
        colorRules.add(newMapping);
        if (!getPalette().contains(newColor)) {
            addToPalette(newColor);
        }
        rulesChanged();
        return true;
    }

    // Arbitrary colour (if layer on), else first enabled matching tag rule (if layer on).
    Color resolveColor(int historyId, List<String> tags) {
        if (arbitraryLayerEnabled) {
            Color historyColor = historyColors.get(historyId);
            if (historyColor != null) {
                return historyColor;
            }
        }
        if (!tagLayerEnabled || tags == null) {
            return null;
        }
        for (ColorMapping colorMapping : colorRules) {
            if (!colorMapping.isEnabled()) {
                continue;
            }
            String tag = colorMapping.getTag();
            if (tag != null && tags.contains(tag)) {
                return colorMapping.getColor();
            }
        }
        return null;
    }
}
