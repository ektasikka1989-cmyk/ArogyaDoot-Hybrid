import json,numpy as np
from common import *
import sys
ST=len(sys.argv)>1
E,T,M=load_db(); S=load_sets()
if ST: S=[(a,b,[strip(c) for c in cs],g) for a,b,cs,g in S]
QE={k:np.array(v,dtype=np.float32) for k,v in json.load(open(EV+'/qemb.json')).items()}
bm=BM25(T)
def dense(q,k):
    s=E@QE[q]; o=np.argsort(-s)[:k]; return [int(i) for i in o],float(s[o[0]])
def rrf(lists,k,K=60):
    sc={}
    for L in lists:
        for r,i in enumerate(L): sc[i]=sc.get(i,0)+1/(K+r+1)
    return [i for i,_ in sorted(sc.items(),key=lambda x:-x[1])[:k]]
def rr_(lanes):
    out=[];seen=set()
    for r in range(max(map(len,lanes),default=0)):
        for L in lanes:
            if r<len(L) and L[r] not in seen: seen.add(L[r]); out.append(L[r])
    return out
P=[]
for setn,o,cs,groups in S:
    d={c:dense(c,30) for c in cs}; do=dense(o,30)
    weak=any(d[c][1]<0.86 for c in cs)
    A=[d[c][0][:10] for c in cs]+([do[0][:10]] if weak else [])
    Bl=[rrf([d[c][0][:20],bm.search(c,20)],10) for c in cs]+([rrf([do[0][:20],bm.search(o,20)],10)] if weak else [])
    Cl=[rrf([d[c][0][:30],bm.search(c,30)],20) for c in cs]+[rrf([do[0][:30],bm.search(o,30)],20)]
    P.append(dict(set=setn,o=o,cs=cs,groups=groups,weak=weak,A=rr_(A),B=rr_(Bl),C=rr_(Cl)))
json.dump(P,open(EV+('/pools_s.json' if ST else '/pools.json'),'w'))
import statistics as st
print('weak',sum(p['weak'] for p in P),'/',len(P)); print({k:st.mean(len(p[k]) for p in P) for k in 'ABC'})
print('pairs',sum(len(set(p['A']+p['B']+p['C']))*(1+len(p['cs'])) for p in P))
