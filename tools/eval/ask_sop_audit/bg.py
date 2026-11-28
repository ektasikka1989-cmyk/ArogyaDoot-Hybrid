import json,rr,common,time
E,T,M=common.load_db(); import sys; P=json.load(open(common.EV+'/'+(sys.argv[1] if len(sys.argv)>1 else 'pools.json'))); C=rr.load()
pairs=[(q,i) for p in P for i in sorted(set(p['A']+p['B']+p['C'])) for q in [p['o']]+p['cs']]
while True:
    left=rr.fill(C,pairs,T,145); rr.save(C); print(len(C),left,flush=True); break
    if left==0: break
