import json,re,sys,itertools,statistics as st,collections,os
import rr,common
exec(open('score.py').read().split("V=[")[0].split("E,T,M=common.load_db()")[0])
E,T,M=common.load_db(); P=json.load(open(common.EV+'/'+os.environ.get('POOLS','pools_s.json'))); C=rr.load()
def mtc(g,t): return re.search(g,t,re.I) is not None
exec("SUBJ"+open('score.py').read().split("SUBJ",1)[1].split("def choose")[0])
def shortlist(p,k=6):
    o,cs=p['o'],p['cs']; pool=[i for i in p['B'] if all((q,i) in C for q in [o]+cs)]
    if len(pool)<len(p['B']): return None
    ranks=[sorted(pool,key=lambda i:-(C[(o,i)]+C[(c,i)])/2) for c in cs]; lab={}
    for r in range(len(pool)):
        for ci,R in enumerate(ranks):
            if R[r] not in lab: lab[R[r]]=ci
            if len(lab)>=k: return list(lab.items())
    return list(lab.items())
def cov(p,ids,strict):
    sr=subj(p['o']); ok=lambda t:(not strict or sr is None or re.search(sr,t,re.I))
    G=p['groups']; return sum(any(mtc(g,T[i]) and ok(T[i]) for i in ids) for g in G)/len(G)
sets=sys.argv[1:] or ['s25','c20','s50','s40','h36']
R=collections.defaultdict(lambda: collections.defaultdict(list)); skipped=0; rows=[]
for p in P:
    if p['set'] not in sets: continue
    sl=shortlist(p)
    if sl is None: skipped+=1; continue
    ids=[i for i,_ in sl]; multi='multi' if len(p['cs'])>=2 else 'single'
    for strict in (0,1):
        s='strict' if strict else 'loose'
        top3=cov(p,ids[:3],strict); all6=cov(p,ids,strict)
        best3=max([cov(p,list(c),strict) for c in itertools.combinations(ids,min(3,len(ids)))] or [0])
        for name,v in [('A. today: top 3 of shortlist (pick keeps order)',top3),('B. today, perfect pick: best 3 of 6',best3),('C. one problem at a time: all 6',all6)]:
            R[(multi,s)][name].append(float(v==1.0))
        if strict and p['set']=='h36': rows.append((p['o'][:60],len(p['cs']),top3,best3,all6,[M[i].split('|')[0][:28]+' '+M[i].split('|')[1] for i in ids]))
print('skipped (rerank not done):',skipped)
for key in sorted(R):
    print('\n==',key,'n=',len(next(iter(R[key].values()))),'(share of questions with EVERY expected topic in the passages the model reads)')
    for name,v in R[key].items(): print(f"  {name:52s} {st.mean(v):.3f}")
if rows:
    print('\n36-question detail (strict): top3 / best3 / all6')
    for r in rows: print(f"  {r[1]}c {r[2]:.2f} {r[3]:.2f} {r[4]:.2f} | {r[0]}")
