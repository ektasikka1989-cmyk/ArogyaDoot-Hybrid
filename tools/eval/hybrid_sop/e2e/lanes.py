import json,sys,urllib.request
R={}
for l in open('results_50.jsonl'):
    o=json.loads(l); R[(o['id'],o['mode'])]=o
def ret(q):
    req=urllib.request.Request('http://127.0.0.1:8765/retrieve',data=json.dumps({'q':q}).encode(),headers={'Content-Type':'application/json'})
    return json.loads(urllib.request.urlopen(req,timeout=120).read())
cases=json.loads(sys.argv[1])
for i,gold in cases.items():
    o=R[(i,'all6')]; cs=o['interpretation']
    print(f"\n### {i}: {o['q']}\n  planner concerns: {cs}  gold: {gold}")
    for q in cs+['(question) '+o['q']]:
        qq=q.replace('(question) ','')
        r=ret(qq); ids=[s['chunkId'] for s in r['sources']]
        hit=[(g,ids.index(g)+1) for g in gold if g in ids]
        print(f"  lane '{q[:60]}': best={r['best']:.3f} gold_rank={hit or 'not in top 10'}")
    for m in ('all6','one_answer'):
        cards=[(c['title'][:20],c['page']) for c in R[(i,m)]['cards']]
        print(f"  {m} shortlist/pages: {cards}")
