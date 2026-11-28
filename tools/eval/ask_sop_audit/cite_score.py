"""Score Ask SOP answers for citation correctness with the app's own re-ranker (relative rule, works for Hindi too).
usage: python3 cite_score.py answers.jsonl meta.json      (checkpointed: re-run until it prints the table)"""
import json,re,sys,os,pickle,collections,rr,common
A=[json.loads(l) for l in open(sys.argv[1],encoding='utf-8') if l.strip()]; meta=json.load(open(sys.argv[2],encoding='utf-8'))
ACT=re.compile(r'(?i)^[\s*#_-]*ACTION\s*[:：].*$'); CIT=re.compile(r'\[([\d,\s]+)\]')
rows=[]
for a in A:
    if a['id'] not in meta or not a.get('answer'): continue
    ps=meta[a['id']]['passages']
    for line in a['answer'].splitlines():
        if ACT.match(line) or not line.strip(): continue
        line=re.sub(r'([.!?।])\s*((?:\[[\d,\s]+\]\s*)+)',lambda m:' '+m.group(2).strip()+m.group(1),line)
        for s in re.split(r'(?<=[.!?।])\s+',line):
            body=CIT.sub('',s).strip(' -*•:#'); 
            if len(body.split())<4: continue
            c=[int(n) for g in CIT.findall(s) for n in re.findall(r'\d+',g)]
            rows.append((a['id'],a['variant'],body,c,ps))
CP=common.EV+'/citescore.pkl'; C=pickle.load(open(CP,'rb')) if os.path.exists(CP) else {}
T={}; pairs=[]
for r in rows:
    for k,p in enumerate(r[4],1): T[(r[0],k)]=p; pairs.append((r[2],(r[0],k)))
left=rr.fill(C,pairs,T,140); pickle.dump(C,open(CP,'wb'))
if left: print('scored so far; pairs left',left,'- run again'); sys.exit()
st=collections.defaultdict(collections.Counter)
for r in rows:
    sc={k:C[(r[2],(r[0],k))] for k in range(1,len(r[4])+1)}; s=st[r[1]]; s['statements']+=1
    valid=[k for k in r[3] if k in sc]
    if not r[3]: s['uncited']+=1; continue
    if len(valid)<len(r[3]): s['number_out_of_range']+=1
    best=max(sc,key=sc.get); cited=max((sc[k] for k in valid),default=-99)
    if best not in valid and sc[best]-cited>=3: s['wrong_number']+=1
    elif cited< -3: s['weak_support']+=1
    else: s['ok']+=1
for v,s in st.items():
    n=s['statements']; print(v,dict(s),' wrong-number %.0f%%  uncited %.0f%%'%(100*s['wrong_number']/n,100*s['uncited']/n))
