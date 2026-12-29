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
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.jdo.JDOObjectNotFoundException;
import javax.jdo.PersistenceManager;
import javax.jdo.PersistenceManagerFactory;
import javax.jdo.Query;
import javax.jdo.Transaction;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

class NeonmarkerDao implements NeonmarkerStore {

    private static final Logger LOGGER = LogManager.getLogger(NeonmarkerDao.class);

    @Override
    public List<ColorMapping> loadRules() {
        return read(
                pm -> {
                    Query<TagRuleEntry> query = pm.newQuery(TagRuleEntry.class);
                    query.setOrdering("sortOrder ASC");
                    List<ColorMapping> rules = new ArrayList<>();
                    for (TagRuleEntry entry : query.executeList()) {
                        ColorMapping rule =
                                new ColorMapping(entry.getTag(), new Color(entry.getColor(), true));
                        rule.setEnabled(entry.isEnabled());
                        rules.add(rule);
                    }
                    return rules;
                });
    }

    @Override
    public Map<Integer, Color> loadHistoryColors() {
        return read(
                pm -> {
                    Map<Integer, Color> colors = new HashMap<>();
                    for (HistoryColorEntry entry :
                            pm.newQuery(HistoryColorEntry.class).executeList()) {
                        colors.put(entry.getHistoryId(), new Color(entry.getColor(), true));
                    }
                    return colors;
                });
    }

    @Override
    public Map<String, String> loadSettings() {
        return read(
                pm -> {
                    Map<String, String> settings = new HashMap<>();
                    for (SettingEntry entry : pm.newQuery(SettingEntry.class).executeList()) {
                        settings.put(entry.getKey(), entry.getValue());
                    }
                    return settings;
                });
    }

    @Override
    public void saveRules(List<ColorMapping> rules) {
        write(
                pm -> {
                    Query<TagRuleEntry> query = pm.newQuery(TagRuleEntry.class);
                    query.setOrdering("sortOrder ASC");
                    List<TagRuleEntry> existing = query.executeList();
                    int order = 0;
                    for (ColorMapping rule : rules) {
                        if (rule.getTag() == null) {
                            continue;
                        }
                        int rgb = rule.getColor().getRGB();
                        if (order >= existing.size()) {
                            pm.makePersistent(
                                    new TagRuleEntry(order, rule.getTag(), rgb, rule.isEnabled()));
                        } else {
                            // Reuse rows by position; only changed fields are written.
                            TagRuleEntry entry = existing.get(order);
                            if (order != entry.getSortOrder()) {
                                entry.setSortOrder(order);
                            }
                            if (!rule.getTag().equals(entry.getTag())) {
                                entry.setTag(rule.getTag());
                            }
                            if (rgb != entry.getColor()) {
                                entry.setColor(rgb);
                            }
                            if (rule.isEnabled() != entry.isEnabled()) {
                                entry.setEnabled(rule.isEnabled());
                            }
                        }
                        order++;
                    }
                    if (order < existing.size()) {
                        pm.deletePersistentAll(existing.subList(order, existing.size()));
                    }
                });
    }

    @Override
    public void putHistoryColors(Collection<Integer> historyIds, Color color) {
        write(
                pm -> {
                    Set<Integer> newIds = new LinkedHashSet<>(historyIds);
                    for (HistoryColorEntry entry : findHistoryColors(pm, historyIds)) {
                        entry.setColor(color.getRGB());
                        newIds.remove(entry.getHistoryId());
                    }
                    pm.makePersistentAll(
                            newIds.stream()
                                    .map(id -> new HistoryColorEntry(id, color.getRGB()))
                                    .toList());
                });
    }

    @Override
    public void deleteHistoryColors(Collection<Integer> historyIds) {
        write(pm -> pm.deletePersistentAll(findHistoryColors(pm, historyIds)));
    }

    /** Gets the existing entries for the given IDs with a single query. */
    private static List<HistoryColorEntry> findHistoryColors(
            PersistenceManager pm, Collection<Integer> historyIds) {
        Query<HistoryColorEntry> query = pm.newQuery(HistoryColorEntry.class);
        query.setFilter(":ids.contains(historyId)");
        query.setParameters(historyIds);
        return query.executeList();
    }

    @Override
    public void saveSetting(String key, String value) {
        write(
                pm -> {
                    try {
                        pm.getObjectById(SettingEntry.class, key).setValue(value);
                    } catch (JDOObjectNotFoundException e) {
                        pm.makePersistent(new SettingEntry(key, value));
                    }
                });
    }

    /** Throws if the data can't be read, so a failure isn't mistaken for there being none. */
    private static <T> T read(Function<PersistenceManager, T> action) {
        PersistenceManagerFactory pmf = TableJdo.getPmf();
        if (pmf == null) {
            throw new IllegalStateException("The Neonmarker database is not open.");
        }
        PersistenceManager pm = pmf.getPersistenceManager();
        try {
            return action.apply(pm);
        } finally {
            pm.close();
        }
    }

    private static void write(Consumer<PersistenceManager> action) {
        PersistenceManagerFactory pmf = TableJdo.getPmf();
        if (pmf == null) {
            return;
        }
        PersistenceManager pm = pmf.getPersistenceManager();
        Transaction tx = pm.currentTransaction();
        try {
            tx.begin();
            action.accept(pm);
            tx.commit();
        } catch (Exception e) {
            LOGGER.warn("Failed to persist Neonmarker data:", e);
        } finally {
            if (tx.isActive()) {
                tx.rollback();
            }
            pm.close();
        }
    }
}
