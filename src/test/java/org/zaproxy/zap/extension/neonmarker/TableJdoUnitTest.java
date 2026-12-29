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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.jdo.PersistenceManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.parosproxy.paros.db.Database;
import org.parosproxy.paros.db.DatabaseServer;

/** Lifecycle tests for {@link TableJdo} against a real in-memory HSQLDB. */
class TableJdoUnitTest {

    private DatabaseServer server;
    private List<String> listenerCalls;
    private Database db;

    @BeforeEach
    void setUp() {
        String url = "jdbc:hsqldb:mem:neonmarker-" + UUID.randomUUID();
        server =
                new DatabaseServer() {
                    @Override
                    public String getUrl() {
                        return url;
                    }

                    @Override
                    public String getUser() {
                        return "SA";
                    }

                    @Override
                    public String getPassword() {
                        return "";
                    }
                };
        listenerCalls = new ArrayList<>();
        db =
                (Database)
                        Proxy.newProxyInstance(
                                Database.class.getClassLoader(),
                                new Class<?>[] {Database.class},
                                (proxy, method, args) -> {
                                    String name = method.getName();
                                    if ("getDatabaseServer".equals(name)) {
                                        return server;
                                    }
                                    if (name.endsWith("DatabaseListener")) {
                                        listenerCalls.add(name);
                                    }
                                    return null;
                                });
    }

    @AfterEach
    void tearDown() {
        TableJdo.closePmf();
    }

    @Test
    void shouldHaveNoPmfBeforeOpen() {
        assertNull(TableJdo.getPmf());
    }

    @Test
    void shouldRegisterListenerAndOpenPmf() throws Exception {
        // When
        new TableJdo(db);
        // Then
        assertEquals(List.of("addDatabaseListener"), listenerCalls);
        assertNotNull(TableJdo.getPmf());
    }

    @Test
    void shouldNotRegisterListenerWhenOpenFails() {
        // Given
        server =
                new DatabaseServer() {
                    @Override
                    public String getUrl() {
                        return "jdbc:invalid:neonmarker";
                    }

                    @Override
                    public String getUser() {
                        return "SA";
                    }

                    @Override
                    public String getPassword() {
                        return "";
                    }
                };
        // When / Then
        assertThrows(Exception.class, () -> new TableJdo(db));
        assertEquals(List.of(), listenerCalls);
    }

    @Test
    void shouldClosePmfOnClosing() throws Exception {
        // Given
        TableJdo tableJdo = new TableJdo(db);
        PersistenceManagerFactory pmf = TableJdo.getPmf();
        // When
        tableJdo.closing(server);
        // Then
        assertNull(TableJdo.getPmf());
        assertTrue(pmf.isClosed());
        assertDoesNotThrow(() -> tableJdo.closing(server));
    }

    @Test
    void shouldRemoveListenerAndClosePmfOnUnload() throws Exception {
        // Given
        TableJdo tableJdo = new TableJdo(db);
        // When
        tableJdo.unload();
        // Then
        assertEquals(List.of("addDatabaseListener", "removeDatabaseListener"), listenerCalls);
        assertNull(TableJdo.getPmf());
    }

    @Test
    void shouldKeepDataWhenSessionReopened() throws Exception {
        // Given
        TableJdo tableJdo = new TableJdo(db);
        new NeonmarkerDao().saveRules(List.of(new ColorMapping("A", Color.RED)));
        tableJdo.closing(server);
        // When
        tableJdo.databaseOpen(server);
        // Then
        List<ColorMapping> rules = new NeonmarkerDao().loadRules();
        assertEquals(1, rules.size());
        assertEquals("A", rules.get(0).getTag());
    }

    @Test
    void shouldNoOpDaoWhenClosed() throws Exception {
        // Given
        new TableJdo(db).closing(server);
        NeonmarkerDao dao = new NeonmarkerDao();
        // When / Then
        assertDoesNotThrow(() -> dao.saveRules(List.of(new ColorMapping("A", Color.RED))));
        assertThrows(IllegalStateException.class, dao::loadRules);
    }
}
