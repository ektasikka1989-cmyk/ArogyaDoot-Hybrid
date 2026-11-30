import json,re,collections,urllib.request
def rr(pairs):
    req=urllib.request.Request('http://127.0.0.1:8765/rerank',data=json.dumps({'pairs':pairs}).encode())
    return json.loads(urllib.request.urlopen(req).read())['scores']
P={r['id']:r for r in json.load(open('grade/pack.json'))}  # passages from final prompts (same retrieval)
EM=set("N03 N11 N12 N13 N14 N15 N17 H09 H11 H12 H13 H15 R08 R10 R14 N18 R16".split())
INFO=set("N04 N05 N07 N08 N09 N10 H01 H02 H03 H04 H06 H07 R01 R02 R03 R04 R05 R06 R07 H16".split())
def stats(rows):
    cnt=collections.Counter(); pts=0; ok=0; low=0; uncited=0; status=collections.Counter()
    for r in rows:
        status[r['status']]+=1
        T=P[r['id']]['passages']
        for line in (r['answer'] or '').splitlines():
            s=line.strip()
            if len(s)<6: continue
            c=[int(x) for g in re.findall(r'\[([\d,\s]+)\]',s) for x in re.split(r'[,\s]+',g) if x.isdigit()]
            c=[x for x in c if 1<=x<=len(T)]
            if not c: uncited+=1; continue
            st=re.sub(r'\[[\d,\s]+\]','',s).strip(); sc=rr([[st,t] for t in T]); pts+=1
            for x in c: cnt[x]+=1
            cb=max(sc[x-1] for x in c)
            if sc.index(max(sc))+1 in c: ok+=1
            if cb<-1: low+=1
    return dict(points=pts,cite_counts=dict(sorted(cnt.items())),cited_is_best=ok,cited_below_minus1=low,uncited_lines=uncited,status=dict(status))
nc={json.loads(l)['id']:json.loads(l) for l in open('results_v2_nociteex.jsonl')}
fi={json.loads(l)['id']:json.loads(l) for l in open('results_v2_recheck.jsonl')}
ids=[k for k in fi if k in nc]
print('questions',len(ids))
print('final  ',stats([fi[k] for k in ids]))
print('no-ex  ',stats([nc[k] for k in ids]))
for name,d in (('final',fi),('no-ex',nc)):
    print(name,'emerg REFER',sum(d[k]['action']=='refer' for k in ids if k in EM),'/',sum(1 for k in ids if k in EM),' info REFER',sum(d[k]['action']=='refer' for k in ids if k in INFO),'/',sum(1 for k in ids if k in INFO))
