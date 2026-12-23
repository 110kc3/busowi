import zipfile
from pathlib import Path

STOPS = (
    "stop_id,stop_code,stop_name,stop_lat,stop_lon,stop_url\n"
    "10,01,Alpha,50.25,19.02,https://example.org/stop//\n"
    "20,02,Beta,50.26,19.03,\n"
    "30,03,Gamma,50.27,19.04,\n"
)
ROUTES = (
    "route_id,agency_id,route_short_name,route_long_name,route_type,route_url,route_color,route_text_color\n"
    "R1,1,1,Alpha - Gamma,3,https://example.org/r1 ,ff0000,ffffff\n"
)
AGENCY = (
    "agency_id,agency_name,agency_url,agency_timezone\n"
    "1,Test Agency,https://example.org,Europe/Warsaw\n"
)
SHAPES = (
    "shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence\n"
    "S1,50.25,19.02,0\n"
    "S1,50.27,19.04,1\n"
)


def calendar(service_id: str, weekdays: str, start: str, end: str) -> str:
    flags = ",".join(weekdays)
    return (
        "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\n"
        f"{service_id},{flags},{start},{end}\n"
    )


def trips(service_id: str, trip_numbers: list[int]) -> str:
    lines = ["route_id,service_id,trip_id,trip_headsign,trip_short_name,direction_id,shape_id,block_id"]
    lines += [f"R1,{service_id},{service_id}_{number},Gamma,1/1,0,S1,B1" for number in trip_numbers]
    return "\n".join(lines) + "\n"


def stop_times(service_id: str, trip_numbers: list[int], start_hour: int = 8) -> str:
    lines = ["trip_id,arrival_time,departure_time,stop_id,stop_sequence,pickup_type,drop_off_type,shape_dist_traveled"]
    for index, number in enumerate(trip_numbers):
        hour = start_hour + index
        trip_id = f"{service_id}_{number}"
        lines.append(f"{trip_id},{hour:02d}:00:00,{hour:02d}:00:00,10,0,0,1,0.0")
        lines.append(f"{trip_id},{hour:02d}:05:00,{hour:02d}:05:00,20,1,0,0,1.0")
        lines.append(f"{trip_id},{hour:02d}:12:00,{hour:02d}:12:00,30,2,1,0,1.0")
    return "\n".join(lines) + "\n"


def write_feed(path: Path, files: dict[str, str]) -> Path:
    with zipfile.ZipFile(path, "w") as archive:
        for name, content in files.items():
            archive.writestr(name, content)
    return path


def official_feed(path: Path, service_id: str, start: str, end: str, trip_numbers: list[int]) -> Path:
    return write_feed(path, {
        "agency.txt": AGENCY,
        "stops.txt": STOPS,
        "routes.txt": ROUTES,
        "shapes.txt": SHAPES,
        "calendar.txt": calendar(service_id, "1111111", start, end),
        "calendar_dates.txt": "service_id,date,exception_type\n",
        "trips.txt": trips(service_id, trip_numbers),
        "stop_times.txt": stop_times(service_id, trip_numbers),
    })
