# PostgreSQL MCP Server

[![CI](https://github.com/Awvyyy/postgres-mcp-server/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Awvyyy/postgres-mcp-server/actions/workflows/ci.yml)

A Java 25 and Spring AI server that lets an MCP client document a PostgreSQL schema, find tables without primary keys and read reports selected by a database administrator. It runs over **stdio**. It needs no model API key or HTTP listener.

[Try it locally](#try-it-locally) · [Client setup](#client-setup) · [Design](#design-and-limits) · [Tests](#tests)

## Tools

| Tool | Arguments | Result |
| --- | --- | --- |
| `list_relations` | None | Up to 100 visible tables and views in the configured schema |
| `describe_table` | `table` | Markdown documentation with types, nullability, primary keys and local foreign keys |
| `analyze_schema` | None | Up to 100 visible tables that lack a primary key |
| `list_reports` | None | Configured report names |
| `run_report` | `name` | Up to 50 rows from an explicitly allowed view, with a truncation flag |

For example, ask your client to document `orders`, explain its relationship to `customers`, and summarize sales using `order_totals`. The [example schema](examples/shop.sql) produces this report.

```json
{"truncated":false,"rows":[{"order_count":2,"total":42}]}
```

## Try it locally

Use JDK 25, Docker and a fresh disposable PostgreSQL container. Run the following in a POSIX shell at the repository root. On Windows, use `mvnw.cmd` for Maven.

```sh
sh mvnw verify
docker run -d --name catalog-demo -p 127.0.0.1:55432:5432 -e POSTGRES_PASSWORD=local_ci_only postgres:17-alpine
until docker exec catalog-demo pg_isready -h 127.0.0.1 -U postgres; do sleep 1; done
docker exec -i catalog-demo psql -U postgres -v ON_ERROR_STOP=1 < examples/shop.sql
export MCP_DB_URL=jdbc:postgresql://127.0.0.1:55432/postgres
export MCP_DB_USER=catalog_demo
export MCP_DB_PASSWORD=demo_only
export MCP_SCHEMA=shop
export MCP_ALLOWED_VIEWS=order_totals,numbers
node scripts/smoke.mjs
```

The last command needs Node.js 22+ for the test client only. Use `docker rm -f -v catalog-demo` when you finish the demo. This removes its disposable data.

## Client setup

Build the JAR locally or download the artifact from a successful [CI run](https://github.com/Awvyyy/postgres-mcp-server/actions/workflows/ci.yml). For clients using an `mcpServers` configuration, set an absolute path and pass the environment variables through the client’s environment or secret store.

```json
{
  "mcpServers": {
    "postgres-catalog": {
      "command": "java",
      "args": ["-jar", "/absolute/path/to/target/postgres-mcp-server.jar"]
    }
  }
}
```

| Variable | Meaning |
| --- | --- |
| `MCP_DB_URL` | PostgreSQL JDBC URL supplied by the operator |
| `MCP_DB_USER`, `MCP_DB_PASSWORD` | Credentials for a dedicated read-only role |
| `MCP_SCHEMA` | Application schema, defaults to `public` |
| `MCP_ALLOWED_VIEWS` | Comma-separated report view names, empty by default |

## Design and limits

The [tool layer](src/main/java/io/github/awvyyy/postgres/CatalogTools.java) formats responses. The [catalog](src/main/java/io/github/awvyyy/postgres/Catalog.java) runs fixed metadata queries and checks each report name against the configured list and PostgreSQL view metadata. Tools accept no SQL text. Identifiers use lowercase ASCII letters, digits and underscores and cannot begin with a digit. System schemas are excluded.

The database role defines the access boundary. Give it only the visibility and report privileges you intend to share. Use a schema controlled by a trusted owner and review view definitions and functions before enabling them. Metadata can reveal names and relationships. Report contents can reach the connected client. Treat all returned values as untrusted data.

The pool requests read-only connections and limits statement execution to five seconds. Table documentation stops after 200 columns. Report rows over 4 KiB are rejected. Reports have no guaranteed row order. Use narrow, pre-aggregated views for predictable answers.

## Tests

`sh mvnw verify` runs the Java unit tests. [CI](.github/workflows/ci.yml) also runs a [JSON-RPC client](scripts/smoke.mjs) against the packaged server and PostgreSQL 17. It checks MCP initialization, tool discovery, schema isolation, keys, view-only execution and truncation.
