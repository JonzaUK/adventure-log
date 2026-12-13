"""Small, polite client for the OSRS Wiki (oldschool.runescape.wiki) and its prices API.

The Wiki asks automated clients to send a descriptive User-Agent; set PLANNER_UA to
add your own contact details (e.g. "... - contact: you@example.com"). Responses are
cached in tools/.cache/wiki so reruns during development don't hammer the Wiki.
"""
import hashlib, json, os, time, urllib.error, urllib.parse, urllib.request

UA = os.environ.get("PLANNER_UA", "osrs-adventure-planner/0.1 (open-source goal planner data generator)")
API = "https://oldschool.runescape.wiki/api.php"
CACHE = os.path.join(os.path.dirname(os.path.abspath(__file__)), ".cache", "wiki")
_last = [0.0]

def _get(url, ttl=6 * 3600, use_cache=True):
    os.makedirs(CACHE, exist_ok=True)
    path = os.path.join(CACHE, hashlib.sha1(url.encode()).hexdigest())
    if use_cache and os.path.exists(path) and time.time() - os.path.getmtime(path) < ttl:
        return open(path, encoding="utf-8").read()
    if os.environ.get("WIKI_DEBUG"): print("GET", url[:200], flush=True)
    wait = 1.0 - (time.time() - _last[0])  # at most ~1 request a second
    if wait > 0: time.sleep(wait)
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept-Encoding": "identity"})
    for attempt in range(4):  # a stalled or dropped connection is retried, with backoff
        try:
            with urllib.request.urlopen(req, timeout=30) as r: body = r.read().decode("utf-8")
            break
        except (OSError, urllib.error.URLError) as e:
            if attempt == 3 or getattr(e, "code", 500) < 500: raise
            time.sleep(2 ** attempt)
    _last[0] = time.time()
    open(path, "w", encoding="utf-8").write(body)
    return body

def raw(title, **kw):
    """Wikitext of a page."""
    return _get("https://oldschool.runescape.wiki/index.php?" + urllib.parse.urlencode({"title": title, "action": "raw"}), **kw)

def api(**params):
    params.setdefault("format", "json")
    return json.loads(_get(API + "?" + urllib.parse.urlencode(params)))

def bucket(query):
    """Run a Bucket query, e.g. "bucket('quest').select('page_name','json').limit(500).run()"."""
    d = api(action="bucket", query=query)
    if "error" in d: raise RuntimeError(d["error"])
    return d["bucket"]

def bucket_all(build, page=500):
    """Page through a Bucket query; build(limit, offset) returns the query string."""
    out, off = [], 0
    while True:
        rows = bucket(build(page, off))
        out += rows
        if len(rows) < page: return out
        off += page

def prices(endpoint):
    return json.loads(_get("https://prices.runescape.wiki/api/v1/osrs/" + endpoint, ttl=300))

def revision(title):
    """Latest revision id of a page, recorded in outputs so data can be traced back."""
    d = api(action="query", prop="revisions", titles=title, rvprop="ids|timestamp")
    p = next(iter(d["query"]["pages"].values()))
    return {"page": title, "revid": p["revisions"][0]["revid"], "timestamp": p["revisions"][0]["timestamp"]}
