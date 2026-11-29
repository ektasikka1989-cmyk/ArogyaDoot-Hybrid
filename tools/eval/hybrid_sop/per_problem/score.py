import json,re,sys,statistics as st,collections
import rr,common
E,T,M=common.load_db(); P=json.load(open(common.EV+'/'+__import__('os').environ.get('POOLS','pools.json'))); C=rr.load()
def mtc(g,t): return re.search(g,t,re.I) is not None
SUBJ = {
    "newborn": (r"newborn|new born|neonat|navjat|नवजात|shishu|शिशु|just born|day old|days old|\b\d+ din ka", r"newborn|new-born|neonat|baby|infant|young infant|नवजात|शिशु|kmc|cord|breastfe"),
    "pregnant": (r"pregnan|pregnent|garbh|गर्भ|antenatal|\banc\b|month pregnant|mahine ki pregnant", r"pregnan|antenatal|anc\b|गर्भ|expectant|before delivery|during labour|labor"),
    "mother": (r"after delivery|delivery ke baad|post ?partum|postnatal|प्रसव के बाद|delivery hui|new mother|feeding mother|stitches", r"mother|delivery|postnatal|post ?partum|post-partum|प्रसव|माँ|lactat"),
    "adolescent": (r"adolescen|teen|kishori|किशोर|periods?|mahwari|माहवारी|menstru|\b1[2-9] ?(year|saal)", r"adolescen|girl|boy|किशोर|menstru|period|young people|peer"),
    "child": (r"child|baby|bacch|bachch|बच्च|infant|toddler|kid|beta|beti|\b\d+ ?(month|mahine|saal|year)s? (old|ka|ki)|बेटा|बेटी|\d+ साल|\d+ महीने", r"child|children|baby|infant|बच्च|under.?five|under.?5|year old|months? old|young infant|sick child|kid"),
}
ORDER = ["newborn", "pregnant", "mother", "adolescent", "child"]
def subj(q):
    for k in ORDER:
        if re.search(SUBJ[k][0], q.lower()): return SUBJ[k][1]
    return None
def choose(p,pool,mode,k):
    o,cs=p['o'],p['cs']; pool=[i for i in pool if all((q,i) in C for q in [o]+cs)]
    if mode=='none': return pool[:k]
    if mode=='mean': ranks=[sorted(pool,key=lambda i:-(C[(o,i)]+C[(c,i)])/2) for c in cs]
    elif mode=='concern': ranks=[sorted(pool,key=lambda i:-C[(c,i)]) for c in cs]
    elif mode=='orig': ranks=[sorted(pool,key=lambda i:-C[(o,i)])]
    elif mode=='max': ranks=[sorted(pool,key=lambda i:-max(C[(o,i)],C[(c,i)])) for c in cs]
    out=[]
    for r in range(len(pool)):
        for R in ranks:
            if R[r] not in out: out.append(R[r])
            if len(out)>=k: return out
    return out
V=[('A dense10 no-rerank','A','none'),('A current (mean)','A','mean'),('A concern-only','A','concern'),('A max','A','max'),
   ('B hybrid10 mean','B','mean'),('B hybrid10 concern','B','concern'),('C deep hybrid20 mean','C','mean'),('C deep concern','C','concern'),('C deep max','C','max')]
sets=sys.argv[1:] or ['s25','c20','s50','s40']
res=collections.defaultdict(lambda: collections.defaultdict(list))
for p in P:
    if p['set'] not in sets: continue
    G=p['groups']
    for name,pk,mode in V:
        for k in (3,6):
            ch=choose(p,p[pk],mode,k); txt=[T[i] for i in ch]
            cov=sum(any(mtc(g,t) for t in txt) for g in G)/len(G)
            full=float(cov==1.0)
            sr=subj(p['o']); ok=lambda t:(sr is None or re.search(sr,t,re.I))
            scov=sum(any(mtc(g,t) and ok(t) for t in txt) for g in G)/len(G)
            res[name][f'strict@{k}'].append(float(scov==1.0))
            prec=st.mean([sum(mtc(g,t) for g in G)/len(G)>=0.5 for t in txt]) if txt else 0
            res[name][f'cov@{k}'].append(cov); res[name][f'all@{k}'].append(full); res[name][f'prec@{k}'].append(prec)
print('n=',len(res[V[0][0]]['cov@3']),sets)
print(f"{'variant':24s} cov@3  all@3 strc@3 prec@3 | cov@6  all@6 strc@6 prec@6")
for name,_,_ in V:
    r=res[name]; print(f"{name:24s} "+'  '.join(f"{st.mean(r[m]):.3f}" for m in ['cov@3','all@3','strict@3','prec@3'])+' | '+'  '.join(f"{st.mean(r[m]):.3f}" for m in ['cov@6','all@6','strict@6','prec@6']))
