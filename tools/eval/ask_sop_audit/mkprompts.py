import json,re,common,rr,sqlite3
E,T,M=common.load_db(); C=rr.load(); P=json.load(open(common.EV+'/pools_s.json'))
src=open(common.R+'/app/src/main/java/com/example/arfas/SopRagAnswer.kt',encoding='utf-8').read()
INS=re.search(r'const val INSTRUCTIONS = """(.*?)"""',src,re.S).group(1)
db=sqlite3.connect(common.A+'/guide/ASHA_Health_Guide_v2.db')
cols=[r[1] for r in db.execute('pragma table_info(knowledge_sources)')]
tcol='title' if 'title' in cols else cols[1]
titles={}
for r in db.execute(f'select * from knowledge_sources'):
    d=dict(zip(cols,r)); 
    for k in ('source_name','file_name','filename','doc_id'):
        if k in d and d[k]: titles[str(d[k])]=d.get(tcol) or d[k]
OLD7="7. Put the passage number after each fact, like [2]."
assert OLD7 in INS
NEW7=("7. End every sentence with the number of the ONE passage it comes from, like [2]. Before you write a sentence, find the words in "
      "that passage that say it; if no passage says it, do not write the sentence. Never put a number of a passage that does not say it.")
VAR={'now':INS,'cite1':INS.replace(OLD7,NEW7)}
exec(open('score.py').read().split('def choose')[1].join(['def choose','']) if False else '')
def choose(p,pool,k):
    o,cs=p['o'],p['cs']; ranks=[sorted(pool,key=lambda i:-(C[(o,i)]+C[(c,i)])/2) for c in cs]; out=[]
    for r in range(len(pool)):
        for R in ranks:
            if R[r] not in out: out.append(R[r])
            if len(out)>=k: return out
    return out
out=open(common.EV+'/prompts_cite_ab.jsonl','w',encoding='utf-8'); meta={}
for n,p in enumerate([p for p in P if p['set'] in ('s25','c20')]):
    ch=choose(p,p['B'],3); pid=f"{p['set']}_{n:02d}"
    quotes="\n\n".join(f"[{j+1}] ({titles.get(M[i].split('|')[0],M[i].split('|')[0])}, page {M[i].split('|')[1][1:]})\n{T[i]}" for j,i in enumerate(ch))
    meta[pid]={'q':p['o'],'passages':[T[i] for i in ch],'ids':[M[i] for i in ch]}
    for v,ins in VAR.items():
        out.write(json.dumps({'id':pid,'variant':v,'question':p['o'],'system':'','user':f"{ins}\n\nGuideline passages:\n{quotes}\n\nASHA worker's question: {p['o'].strip()}",'max_tokens':1200,'temperature':0.0},ensure_ascii=False)+'\n')
json.dump(meta,open(common.EV+'/prompts_cite_ab_meta.json','w'),ensure_ascii=False)
print(len(meta),'questions x',len(VAR))
