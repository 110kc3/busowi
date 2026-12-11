import csv, sqlite3, sys, os, hashlib, collections
g = sys.argv[1]; out = sys.argv[2]
if os.path.exists(out): os.remove(out)
db = sqlite3.connect(out)
def rows(f):
    with open(os.path.join(g, f), encoding="utf-8-sig") as fh:
        yield from csv.DictReader(fh)
db.execute("create table stops(id integer primary key, name text, code text, lat real, lon real)")
stop_idx = {}
for i, r in enumerate(rows("stops.txt")):
    stop_idx[r["stop_id"]] = i
    db.execute("insert into stops values(?,?,?,?,?)", (i, r["stop_name"], r["stop_code"], float(r["stop_lat"]), float(r["stop_lon"])))
trips = {r["trip_id"]: r for r in rows("trips.txt")}
def t2s(t):
    h, m, s = t.split(":"); return int(h)*3600+int(m)*60+int(s)
patterns = {}
pattern_trips = collections.defaultdict(list)
cur_trip, cur = None, []
def flush():
    if not cur_trip: return
    cur.sort()
    seq = tuple(stop_idx[s] for _, s, _ in cur)
    base = cur[0][2]
    offs = tuple(d - base for _, _, d in cur)
    key = (seq, offs)
    pid = patterns.setdefault(key, len(patterns))
    tr = trips[cur_trip]
    pattern_trips[pid].append((tr["route_id"], tr["service_id"], tr["trip_headsign"], base))
for r in rows("stop_times.txt"):
    if r["trip_id"] != cur_trip:
        flush(); cur_trip, cur = r["trip_id"], []
    cur.append((int(r["stop_sequence"]), r["stop_id"], t2s(r["departure_time"])))
flush()
db.execute("create table pattern_stops(pattern integer, seq integer, stop integer, offset integer, primary key(pattern, seq)) without rowid")
for (seq, offs), pid in patterns.items():
    db.executemany("insert into pattern_stops values(?,?,?,?)", [(pid, i, s, o) for i, (s, o) in enumerate(zip(seq, offs))])
db.execute("create table trips(id integer primary key, pattern integer, route text, service text, headsign text, start integer)")
uniq = set(); n = 0
for pid, lst in pattern_trips.items():
    for route, svc, hs, base in lst:
        db.execute("insert into trips(pattern,route,service,headsign,start) values(?,?,?,?,?)", (pid, route, svc, hs, base)); n += 1
        uniq.add((pid, route, hs, base))
db.commit(); db.execute("vacuum"); db.close()
print("trips", n, "unique_ignoring_service", len(uniq), "patterns", len(patterns), "pattern_stop_rows", sum(len(k[0]) for k in patterns))
print("sqlite_bytes", os.path.getsize(out))
