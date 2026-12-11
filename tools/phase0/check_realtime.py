import sys, csv, time
from google.transit import gtfs_realtime_pb2
f = gtfs_realtime_pb2.FeedMessage(); f.ParseFromString(open(sys.argv[1],'rb').read())
print("header ts age s:", int(time.time()) - f.header.timestamp, "entities", len(f.entity))
ids = [e.trip_update.trip.trip_id for e in f.entity if e.HasField("trip_update")]
print("sample", ids[:5])
for name, path in [("mirror", sys.argv[2]), ("official", sys.argv[3])]:
    s = {r["trip_id"] for r in csv.DictReader(open(path, encoding="utf-8-sig"))}
    suffix = {t.split("_",1)[-1] for t in s}
    print(name, "exact", sum(i in s for i in ids), "suffix", sum(i.split("_",1)[-1] in suffix for i in ids), "of", len(ids))
d = [stu.departure.delay for e in f.entity for stu in e.trip_update.stop_time_update[:1] if stu.HasField("departure")]
print("delays sample", d[:15])
