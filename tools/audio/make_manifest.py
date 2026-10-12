import json, subprocess, sys, os
root = sys.argv[1]
here = os.path.dirname(os.path.abspath(__file__))
out = os.path.join(root, "audio-opus")
res = []
for line in open(os.path.join(here, "chapters.txt")):
    book, n = line.rstrip("\n").split("|")
    f = f"{book.replace(' ', '_')}_{n}.opus"
    p = os.path.join(out, f)
    if not os.path.exists(p):
        continue
    d = subprocess.check_output(["ffprobe","-v","error","-show_entries","format=duration","-of","csv=p=0",p]).decode().strip()
    res.append({"file": f, "book": book, "chapter": int(n), "duration": round(float(d), 3), "bytes": os.path.getsize(p)})
json.dump(res, open(os.path.join(out, "manifest.json"), "w"), indent=1)
# The app bundles a committed copy (CI has no audio-opus/).
json.dump(res, open(os.path.join(root, "tools", "audio", "manifest.json"), "w"), indent=1)
print("manifest entries:", len(res))
