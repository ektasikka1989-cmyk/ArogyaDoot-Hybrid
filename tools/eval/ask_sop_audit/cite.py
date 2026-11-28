import json,re,rr,common,pickle,os
a=[json.loads(l) for l in open(common.R+'/tools/eval/answers_3n.jsonl')]
rows=[]
for x in a:
    if x['variant'] not in ('c2','c3') or not x.get('answer'): continue
    ps=re.split(r'\n?\[(\d+)\] ',x['evidence']); P={}
    for k in range(1,len(ps)-1,2): P[int(ps[k])]=ps[k+1].split('\n',1)[-1].strip()
    for line in x['answer'].splitlines():
        for s in re.split(r'(?<=[.!?])\s+(?=[A-Z])',line):
            c=[int(n) for g in re.findall(r'\[([\d,\s]+)\]',s) for n in re.findall(r'\d+',g)]
            body=re.sub(r'\[[\d,\s]+\]','',s).strip(' -*:')
            if c and len(body.split())>=4: rows.append((x['id'],x['question'],body,c,P))
CP=common.EV+'/cite.pkl'; C=pickle.load(open(CP,'rb')) if os.path.exists(CP) else {}
T={}; pairs=[]
for r in rows:
    for k,p in r[4].items(): key=(r[0],k); T[key]=p; pairs.append((r[2],key))
left=rr.fill(C,pairs,T,140); pickle.dump(C,open(CP,'wb')); print('statements',len(rows),'left',left)
if left==0:
    sup=uns=mis=0; ex=[]
    for r in rows:
        sc={k:C[(r[2],(r[0],k))] for k in r[4]}
        cited=max((sc[k] for k in r[3] if k in sc),default=-99); best=max(sc,key=sc.get)
        if cited>=1.5: sup+=1
        elif cited<-3: uns+=1
        if best not in r[3] and sc[best]>=1.5 and sc[best]-cited>=3: mis+=1; ex.append((r[1][:50],r[2][:110],r[3],best,round(cited,1),round(sc[best],1)))
    print(f"supported(cited>=1.5) {sup}/{len(rows)}  unsupported(<-3) {uns}  likely-wrong-number {mis}")
    for e in ex[:12]: print(' ',e)
import re
W=lambda s:set(w for w in re.findall(r'[a-z0-9]+',s.lower()) if len(w)>3)
agree=dis=0; samp=[]
for r in rows:
    sc={k:C[(r[2],(r[0],k))] for k in r[4]}
    cited=max((sc[k] for k in r[3] if k in sc),default=-99); best=max(sc,key=sc.get)
    if best not in r[3] and sc[best]>=1.5 and sc[best]-cited>=3:
        w=W(r[2]); oc=max((len(w&W(r[4][k]))/max(1,len(w)) for k in r[3] if k in r[4]),default=0); ob=len(w&W(r[4][best]))/max(1,len(w))
        if ob>oc: agree+=1
        else: dis+=1; samp.append((r[2][:90],r[3],best,round(oc,2),round(ob,2)))
print('word-overlap agrees the cited passage is the worse one:',agree,'disagrees:',dis); [print(' ',s) for s in samp]
