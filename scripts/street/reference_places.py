"""Reference coordinates for the places the street package must cover.

Source of every row: the English Wikipedia article's own coordinate (fetched 2026-12-14), listed in
`source`. They are an independent check on the OSM data, not an input to it: verify_package.py and the
emulator check compare against them and report distances instead of trusting either side.
`confidence` is "page" when the article states the coordinate, "citation" when it came only from a
map link on the page.
"""

# name -> (lat, lon, Persian name fragment, English page, confidence)
PLACES = {
    "Bushehr":    (28.92639, 50.85139, "بوشهر",   "https://en.wikipedia.org/wiki/Bushehr", "page"),
    "Borazjan":   (29.26944, 51.22000, "برازجان", "https://en.wikipedia.org/wiki/Borazjan", "page"),
    "Ganaveh":    (29.58083, 50.51722, "گناوه",   "https://en.wikipedia.org/wiki/Bandar_Ganaveh", "page"),
    "Deylam":     (30.05500, 50.16528, "دیلم",    "https://en.wikipedia.org/wiki/Bandar_Deylam", "page"),
    "Kangan":     (27.83917, 52.06083, "کنگان",   "https://en.wikipedia.org/wiki/Bandar_Kangan", "page"),
    "Asaluyeh":   (27.47444, 52.61139, "عسلویه",  "https://en.wikipedia.org/wiki/Asaluyeh", "page"),
    "Jam":        (27.82111, 52.33056, "جم",      "https://en.wikipedia.org/wiki/Jam,_Iran", "page"),
    "Dayyer":     (27.84028, 51.94000, "دیر",     "https://en.wikipedia.org/wiki/Bandar_Deyr", "page"),
    "Khormoj":    (28.65722, 51.38111, "خورموج",  "https://en.wikipedia.org/wiki/Khormuj", "citation"),
    "Ahram":      (28.88278, 51.27556, "اهرم",    "https://en.wikipedia.org/wiki/Ahram,_Iran", "page"),
    "Bandar Rig": (29.48722, 50.63083, "بندر ریگ", "https://en.wikipedia.org/wiki/Bandar-e_Rig", "citation"),
    "Shabankareh": (29.46972, 50.99389, "شبانکاره", "https://en.wikipedia.org/wiki/Shabankareh", "page"),
}

# Island and refinery views are not towns; kept separate so they are not mistaken for place references.
EXTRA_VIEWS = {
    "Kharg Island": (29.2590, 50.3190),
}

# Pairs whose connecting road is sampled in the coverage report.
CORRIDORS = [
    ("Bushehr", "Borazjan"), ("Bushehr", "Ganaveh"), ("Bushehr", "Khormoj"), ("Borazjan", "Ahram"),
    ("Khormoj", "Ahram"), ("Ganaveh", "Deylam"), ("Dayyer", "Kangan"), ("Kangan", "Jam"),
    ("Jam", "Asaluyeh"), ("Bushehr", "Shabankareh"),
]
