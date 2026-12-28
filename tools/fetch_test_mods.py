"""Downloads the newest Sodium and Sodium Extra for the in-game test."""
import json, os, urllib.parse, urllib.request

def get(url):
    return urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "true-water-ci"})).read()

os.makedirs("testmods", exist_ok=True)
for mod in ["sodium", "sodium-extra"]:
    q = urllib.parse.urlencode({"game_versions": '["1.21.11"]', "loaders": '["fabric"]'})
    v = next(v for v in json.loads(get(f"https://api.modrinth.com/v2/project/{mod}/version?{q}")) if v["version_type"] == "release")
    f = next((f for f in v["files"] if f["primary"]), v["files"][0])
    open(f"testmods/{mod}.jar", "wb").write(get(f["url"]))
    print(mod, v["version_number"])
