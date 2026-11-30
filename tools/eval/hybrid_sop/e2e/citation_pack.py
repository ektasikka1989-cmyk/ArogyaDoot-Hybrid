import json,re,urllib.request
def rr(pairs):
    req=urllib.request.Request('http://127.0.0.1:8765/rerank',data=json.dumps({'pairs':pairs}).encode())
    return json.loads(urllib.request.urlopen(req).read())['scores']
P={}
for l in open('prompts_dbg.jsonl'):
    p=json.loads(l)['prompt']
    if 'You help an ASHA' not in p: continue
    q=p.split("ASHA worker's question: ",1)[1].split('\n\nNow write',1)[0].split('\nShe later added')[0].strip()
    body=p.split('Guideline passages:\n',1)[1].split("\n\nASHA worker's question:",1)[0]
    parts=re.split(r'(?:^|\n\n)\[(\d)\] \(([^\n]*)\)\n',body)
    ps=[(parts[i+1],parts[i+2]) for i in range(1,len(parts)-1,3)]
    P[q]=ps
out=[]
for l in open('results_v2_recheck.jsonl'):
    r=json.loads(l); ps=P[r['q'].strip()]; T=[t for _,t in ps]
    pts=[]
    for line in r['answer'].splitlines():
        s=line.strip()
        if not s: continue
        cites=[int(x) for g in re.findall(r'\[([\d,\s]+)\]',s) for x in re.split(r'[,\s]+',g) if x.isdigit()]
        stmt=re.sub(r'\[[\d,\s]+\]','',s).strip()
        sc=rr([[stmt,t] for t in T])
        pts.append(dict(s=s,cites=cites,scores=[round(x,2) for x in sc]))
    out.append(dict(id=r['id'],lang=r['lang'],q=r['q'],action=r['action'],status=r['status'],src=[h for h,_ in ps],passages=T,points=pts))
json.dump(out,open('grade/pack.json','w'),ensure_ascii=False)
print(len(out), sum(len(o['passages']) for o in out))
