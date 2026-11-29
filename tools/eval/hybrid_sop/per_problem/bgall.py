import json,rr,common,sys
E,T,M=common.load_db(); P=json.load(open(common.EV+'/'+sys.argv[1])); C=rr.load()
keys=sys.argv[2] if len(sys.argv)>2 else 'B'
pairs=[(q,i) for p in P for i in sorted(set(sum((p[k] for k in keys),[]))) for q in [p['o']]+p['cs']]
while True:
    left=rr.fill(C,pairs,T,120); rr.save(C); print(len(C),left,flush=True)
    if left==0: break
