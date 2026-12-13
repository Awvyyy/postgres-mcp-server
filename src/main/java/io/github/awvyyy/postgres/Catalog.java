package io.github.awvyyy.postgres;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Component
class Catalog {
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z_][a-z0-9_]{0,62}");
    private final JdbcTemplate db;
    final String schema;
    final Set<String> views;

    Catalog(JdbcTemplate db, @Value("${catalog.schema}") String schema,
            @Value("${catalog.views}") String allowedViews) {
        this.db = db;
        this.schema = identifier(schema);
        if (schema.startsWith("pg_") || schema.equals("information_schema")) {
            throw new IllegalArgumentException("Select an application schema.");
        }
        views = Arrays.stream(allowedViews.split(",")).map(String::strip)
            .filter(s -> !s.isEmpty()).map(Catalog::identifier).collect(Collectors.toUnmodifiableSet());
    }

    static String identifier(String name) {
        if (name == null || !IDENTIFIER.matcher(name).matches()) {
            throw new IllegalArgumentException("Use an unqualified lowercase identifier.");
        }
        return name;
    }

    record Relation(String name, String kind) {}
    record Column(String name, String type, boolean nullable, boolean primaryKey, String references) {}

    List<Relation> relations() {
        return db.query("""
            SELECT table_name, table_type FROM information_schema.tables
            WHERE table_schema = ? AND table_type IN ('BASE TABLE','VIEW')
              AND table_name ~ '^[a-z_][a-z0-9_]{0,62}$'
            ORDER BY table_name LIMIT 101
            """, (rs, i) -> new Relation(rs.getString(1), rs.getString(2)), schema);
    }

    List<Column> columns(String table) {
        return db.query("""
            SELECT col.column_name, col.data_type, col.is_nullable = 'YES',
                   EXISTS (SELECT 1 FROM pg_constraint k WHERE k.conrelid = c.oid
                           AND k.contype = 'p' AND col.ordinal_position = ANY(k.conkey)),
                   (SELECT string_agg(target.relname || '.' || a.attname, ', ' ORDER BY k.oid)
                    FROM pg_constraint k JOIN pg_class target ON target.oid = k.confrelid
                    JOIN pg_attribute a ON a.attrelid = target.oid
                       AND a.attnum = k.confkey[array_position(k.conkey, col.ordinal_position::smallint)]
                    WHERE k.contype = 'f' AND k.conrelid = c.oid AND target.relnamespace = c.relnamespace
                      AND has_column_privilege(target.oid, a.attnum, 'SELECT'))
            FROM information_schema.columns col
            JOIN pg_namespace n ON n.nspname = col.table_schema
            JOIN pg_class c ON c.relnamespace = n.oid AND c.relname = col.table_name
            WHERE col.table_schema = ? AND col.table_name = ? AND c.relkind IN ('r','p','v')
            ORDER BY col.ordinal_position LIMIT 201
            """, (rs, i) -> new Column(rs.getString(1), rs.getString(2), rs.getBoolean(3),
            rs.getBoolean(4), rs.getString(5)), schema, identifier(table));
    }

    List<String> missingKeys() {
        return db.queryForList("""
            SELECT t.table_name FROM information_schema.tables t
            JOIN pg_namespace n ON n.nspname = t.table_schema
            JOIN pg_class c ON c.relnamespace = n.oid AND c.relname = t.table_name
            WHERE t.table_schema = ? AND t.table_type = 'BASE TABLE'
              AND t.table_name ~ '^[a-z_][a-z0-9_]{0,62}$'
              AND NOT EXISTS (SELECT 1 FROM pg_constraint k WHERE k.conrelid = c.oid AND k.contype = 'p')
            ORDER BY t.table_name LIMIT 101
            """, String.class, schema);
    }

    List<String> report(String name) {
        // Only operator-configured identifiers enter SQL. Never accept a query or a filter string.
        if (!views.contains(identifier(name)) || !Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM information_schema.views
                           WHERE table_schema = ? AND table_name = ?)
            """, Boolean.class, schema, name))) {
            throw new IllegalArgumentException("Unknown report.");
        }
        String sql = "SELECT left(row_to_json(r)::text, 4097) FROM \"" + schema + "\".\"" + name + "\" r LIMIT 51";
        return db.query(sql, (rs, i) -> {
            String json = rs.getString(1);
            if (json.getBytes(StandardCharsets.UTF_8).length > 4096) {
                throw new IllegalArgumentException("Report row too large.");
            }
            return json;
        });
    }
}
