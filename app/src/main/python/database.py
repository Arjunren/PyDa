import csv
import json
import sqlite3
from contextlib import closing
from pathlib import Path


def quote(name):
    return '"' + name.replace('"', '""') + '"'


def display(value):
    if isinstance(value, bytes):
        return "X'" + value.hex() + "'"
    return None if value is None else str(value)


def grid(cursor, limit=100):
    if not cursor.description:
        return {"message": f"{max(cursor.rowcount, 0)} rows affected"}
    rows = cursor.fetchmany(limit + 1)
    return {"columns": [c[0] for c in cursor.description],
            "rows": [[display(v) for v in row] for row in rows[:limit]],
            "more": len(rows) > limit}


def transfer(db, p, table):
    path = Path(p["file"])
    action = p["action"]
    if action == "importSql":
        db.executescript(path.read_text(encoding="utf-8-sig"))
    elif action == "importCsv":
        with path.open(encoding="utf-8-sig", newline="") as stream:
            data = csv.reader(stream)
            cols = next(data)
            names = ",".join(map(quote, cols))
            db.executemany(f"INSERT INTO {table} ({names}) VALUES ({','.join('?' * len(cols))})", data)
    elif action == "backup":
        if path.exists():
            raise ValueError("Choose a new backup filename")
        with closing(sqlite3.connect(path)) as dest:
            db.backup(dest)
    elif action == "dump":
        with path.open("x", encoding="utf-8") as stream:
            for line in db.iterdump():
                stream.write(line + "\n")
    else:
        if action == "result":
            db.execute("PRAGMA query_only=ON")
            cur = db.execute(p["sql"])
        else:
            cur = db.execute("SELECT * FROM " + table)
        with path.open("x", newline="", encoding="utf-8") as stream:
            writer = csv.writer(stream)
            writer.writerow([c[0] for c in cur.description])
            writer.writerows(cur)
    return {"message": f"Completed · {path.name}"}


def dispatch(db, p):
    action = p["action"]
    if action in ("migrationPreview","migrationApply"):
        import re
        import uuid
        from difflib import unified_diff
        sql = p["sql"].strip()
        if not re.match(r"^(CREATE\s+(UNIQUE\s+)?(TABLE|INDEX)|ALTER\s+TABLE|DROP\s+(TABLE|INDEX))\b",sql,re.I):
            raise ValueError("Enter one CREATE, ALTER or DROP statement for a table or index")
        def schema(connection):
            return [r[0]+"\n" for r in connection.execute("SELECT sql FROM sqlite_schema WHERE sql IS NOT NULL ORDER BY type,name")]
        db.execute("BEGIN IMMEDIATE")
        before = schema(db)
        path = Path(db.execute("PRAGMA database_list").fetchone()[2])
        with closing(sqlite3.connect(path)) as source, closing(sqlite3.connect(":memory:")) as trial:
            source.backup(trial)
            trial.execute("PRAGMA foreign_keys=ON")
            trial.execute(sql)
            diff = "".join(unified_diff(before,schema(trial),"current","proposed"))
        if action=="migrationPreview":
            return {"message":diff or "Schema is unchanged"}
        if not diff or diff != p.get("preview"):
            raise ValueError("Refresh the migration preview before applying")
        backup = path.with_name(path.stem+"-before-"+uuid.uuid4().hex[:10]+".db")
        with closing(sqlite3.connect(path)) as source, closing(sqlite3.connect(backup)) as dest:
            source.backup(dest)
        db.execute(sql)
        return {"message":"Migration applied. Backup: "+backup.name}
    if action=="plan":
        import time
        sql=p["sql"]
        db.execute("PRAGMA query_only=ON")
        plan=list(db.execute("EXPLAIN QUERY PLAN "+sql))
        start=time.perf_counter()
        cursor=db.execute(sql)
        if not cursor.description:
            raise ValueError("Enter a SELECT query")
        count=len(cursor.fetchmany(100))
        elapsed=(time.perf_counter()-start)*1000
        return {"message":"\n".join(str(row[-1]) for row in plan)+f"\n{count} preview rows in {elapsed:.2f} ms"}
    name = p.get("table", "")
    table = quote(name)
    if action == "relations":
        tables = [r[0] for r in db.execute("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name")]
        schema = {t: list(db.execute(f"PRAGMA table_info({quote(t)})")) for t in tables}
        edges = []
        for src in tables:
            groups = {}
            for fid, seq, dest, col, target, *_ in db.execute(f"PRAGMA foreign_key_list({quote(src)})"):
                dest = next((t for t in tables if t.lower() == dest.lower()), dest)
                primary = sorted((r[5], r[1]) for r in schema.get(dest, []) if r[5])
                target = target or (primary[seq][1] if seq < len(primary) else None)
                groups.setdefault((fid, dest), []).append((col, target))
            for (_, dest), pairs in groups.items():
                conditions = " AND ".join(f"child.{quote(a)} = parent.{quote(b)}" for a,b in pairs if b)
                edges.append(dict(source=src, target=dest, label=f"{src}.{', '.join(a for a,b in pairs)} → {dest}",
                                  sql=f"SELECT * FROM {quote(src)} AS child JOIN {quote(dest)} AS parent ON {conditions};"
                                  if conditions else "Referenced primary key unavailable"))
        return dict(tables=tables, columns={t:[r[1] for r in rows] for t,rows in schema.items()}, edges=edges)
    if action == "snapshot":
        rows = p["rows"]
        columns = list(dict.fromkeys(key for row in rows for key in row))
        if not columns:
            raise ValueError("The snapshot has no fields")
        db.execute("BEGIN IMMEDIATE")
        db.execute("CREATE TABLE records (" + ",".join(map(quote, columns)) + ")")
        def value(v):
            return json.dumps(v, ensure_ascii=False) if isinstance(v, (dict, list)) else v
        db.executemany("INSERT INTO records VALUES (" + ",".join("?" * len(columns)) + ")",
                       ([value(row.get(col)) for col in columns] for row in rows))
        return {"message": f"{len(rows)} records saved"}
    if action == "overview":
        tables = [r[0] for r in db.execute(
            "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name")]
        counts = [db.execute("SELECT COUNT(*) FROM " + quote(t)).fetchone()[0] for t in tables]
        return {"tables": tables, "counts": counts, "total": sum(counts)}
    if action == "sql":
        return grid(db.execute(p["sql"]))
    if action in ("backup", "dump", "csv", "importCsv", "importSql", "result"):
        return transfer(db, p, table)
    schema = list(db.execute(f"PRAGMA table_info({table})"))
    columns = [row[1] for row in schema]
    if not columns:
        raise ValueError("Select an existing table")
    if action == "schema":
        refs = {r[3]: f"{r[2]}.{r[4]}" for r in db.execute(f"PRAGMA foreign_key_list({table})")}
        return {"columns": ["Column", "Type", "PK", "Not null", "Default", "References"],
                "rows": [[col, typ, str(pk or ""), "Yes" if nn else "", default, refs.get(col, "")]
                         for _, col, typ, nn, default, pk in schema]}
    key = next((alias for alias in ("rowid", "_rowid_", "oid")
                if alias not in [c.lower() for c in columns]), None)
    try:
        if key:
            db.execute(f"SELECT {key} FROM {table} LIMIT 0")
    except sqlite3.OperationalError:
        key = None
    if action == "browse":
        term = p.get("term", "")
        sort = p.get("sort", "")
        params = []
        select = (key + ",") if key else ""
        sql = f"SELECT {select}* FROM {table}"
        if term:
            sql += " WHERE " + " OR ".join(f"CAST({quote(c)} AS TEXT) LIKE ?" for c in columns)
            params = ["%" + term + "%"] * len(columns)
        if sort in columns:
            sql += " ORDER BY " + quote(sort) + (" DESC" if p.get("desc") else " ASC")
        result = grid(db.execute(sql + " LIMIT 51 OFFSET ?", (*params, p.get("page", 0) * 50)), 50)
        if key:
            result["ids"] = [r.pop(0) for r in result["rows"]]
            result["columns"].pop(0)
        return result
    values = p.get("values", {})
    if not values.keys() <= set(columns):
        raise ValueError("Unknown column")
    if action == "insert":
        if values:
            fields = ",".join(map(quote, values))
            marks = ",".join("?" * len(values))
            db.execute(f"INSERT INTO {table} ({fields}) VALUES ({marks})", tuple(values.values()))
        else:
            db.execute(f"INSERT INTO {table} DEFAULT VALUES")
    elif key and action in ("update", "delete"):
        if action == "update":
            fields = ",".join(quote(c) + "=?" for c in values)
            if not fields:
                raise ValueError("No fields changed")
            cur = db.execute(f"UPDATE {table} SET {fields} WHERE {key}=?", (*values.values(), p["id"]))
        else:
            cur = db.execute(f"DELETE FROM {table} WHERE {key}=?", (p["id"],))
        if not cur.rowcount:
            raise ValueError("Record no longer exists")
    else:
        raise ValueError("Use SQL for tables without a rowid")
    return {"message": "Record saved"}


def request(path, payload):
    with closing(sqlite3.connect(path, timeout=3)) as db, db:
        db.execute("PRAGMA foreign_keys=ON")
        return json.dumps(dispatch(db, json.loads(payload)), ensure_ascii=False)
