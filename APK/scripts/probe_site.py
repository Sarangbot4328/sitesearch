import re
import urllib.request

req = urllib.request.Request(
    "https://majorlink2.com",
    headers={"User-Agent": "Mozilla/5.0"},
)
html = urllib.request.urlopen(req, timeout=20).read().decode("utf-8", "replace")
cats = [
    "카지노사이트",
    "토토사이트",
    "무료웹툰",
    "무료드라마",
    "오피사이트",
    "보증업체",
    "후방주의",
    "해외성인",
    "성인숏폼",
    "성인화보",
]
for c in cats:
    print(c, "found" if c in html else "MISSING")

links = re.findall(r'href=["\'](https?://[^"\']+)["\']', html)
print("href count", len(links))
print("html length", len(html))
# rank images?
print("rank imgs", html.count("rank_"))
# sample
for u in links[:10]:
    print(" -", u[:80])
