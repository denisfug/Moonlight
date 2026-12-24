import json,urllib.request,re,os
os.makedirs('out',exist_ok=True)
UA="Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
def post(ep,body,name):
    b={"context":{"client":{"clientName":"WEB_REMIX","clientVersion":VER,"hl":"pt","gl":"BR"}}}; b.update(body)
    r=urllib.request.Request(f"https://music.youtube.com/youtubei/v1/{ep}?prettyPrint=false",json.dumps(b).encode(),{"Content-Type":"application/json","User-Agent":UA,"Origin":"https://music.youtube.com","Referer":"https://music.youtube.com/"})
    try: d=json.load(urllib.request.urlopen(r,timeout=30))
    except Exception as e: print(name,e, getattr(e,'read',lambda:b'')()[:300]); return {}
    json.dump(d,open(f'out/{name}.json','w'),ensure_ascii=False,indent=1); print(name,len(json.dumps(d))); return d
VER="1.20261201.01.00"
def find(o,k):
    if isinstance(o,dict):
        for a,b in o.items():
            if a==k: yield b
            yield from find(b,k)
    elif isinstance(o,list):
        for x in o: yield from find(x,k)
s=post("search",{"query":"coldplay","params":"Eg-KAQwIABAAGAAgASgAMABqChAEEAUQAxAKEAk%3D"},"search_artist")
ids=[b['browseId'] for b in find(s,'browseEndpoint') if b.get('browseId','').startswith('UC')]; print(ids[:3])
a=post("browse",{"browseId":ids[0]},"artist")
eps=[b for b in find(a,'browseEndpoint')]
al=next(b for b in eps if b['browseId'].startswith('MPREb')); post("browse",{"browseId":al['browseId']},"album")
for i,b in enumerate([b['buttonRenderer']['navigationEndpoint'].get('browseEndpoint') for b in find(a,'moreContentButton')]):
    print(b); 
    if b and i<3: post("browse",{k:b[k] for k in('browseId','params') if k in b},f"more{i}")
pl=next((b for b in eps if b['browseId'].startswith('VL')),None)
if pl: post("browse",{"browseId":pl['browseId']},"playlist")
v=next(find(a,'videoId')); post("next",{"videoId":v,"playlistId":"RDAMVM"+v,"isAudioOnly":True},"radio")
