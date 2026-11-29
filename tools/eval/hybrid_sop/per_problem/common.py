import os,re,math,sqlite3,collections,json,numpy as np
H=os.path.expanduser('~'); R=os.environ.get('AROGYA_ROOT',os.path.abspath(os.path.join(os.path.dirname(__file__),'../../../..'))); A=R+'/app/src/main/assets'; Q=R+'/tools/question_eval'
EV=os.environ.get('AUDIT_WORK',os.path.join(H,'ask_sop_audit_work')); os.makedirs(EV,exist_ok=True)
def load_db():
    p=EV+'/db.npz'
    if os.path.exists(p):
        z=np.load(p,allow_pickle=True); return z['E'],list(z['T']),list(z['M'])
    db=sqlite3.connect(A+'/guide/ASHA_Health_Guide_v2.db')
    rows=list(db.execute("select chunk_id,doc_id,source_name,page_number,heading_context,content,embedding from procurement_chunks order by id"))
    E=np.stack([np.frombuffer(r[6],dtype='<f4') for r in rows]); T=[((r[4] or '').strip()+'\n'+(r[5] or '').strip()).strip() for r in rows]
    M=[f"{r[2]}|p{r[3]}|{r[0]}" for r in rows]
    np.savez(p,E=E,T=np.array(T,dtype=object),M=np.array(M,dtype=object)); return E,T,M
tok=lambda s: re.findall(r'[a-z0-9]+|[ऀ-ॿ]+',s.lower())
STOP=set('a an the is are was of to in on for and or what how should i do my me it be with has have having can this that at by from when done should an asha she he her his who which'.split())
class BM25:
    def __init__(s,T):
        s.dt=[tok(t) for t in T]; s.N=len(T); s.avg=sum(map(len,s.dt))/s.N
        s.tf=[collections.Counter(d) for d in s.dt]; s.df=collections.Counter()
        for c in s.tf: s.df.update(c.keys())
        s.inv=collections.defaultdict(list)
        for i,c in enumerate(s.tf):
            for w,f in c.items(): s.inv[w].append((i,f))
    def search(s,q,k):
        sc=collections.defaultdict(float)
        for w in set(x for x in tok(q) if x not in STOP):
            if w not in s.df: continue
            idf=math.log(1+(s.N-s.df[w]+.5)/(s.df[w]+.5))
            for i,f in s.inv[w]: sc[i]+=idf*f*2.2/(f+1.2*(.25+.75*len(s.dt[i])/s.avg))
        return [i for i,_ in sorted(sc.items(),key=lambda x:-x[1])[:k]]
def load_sets():
    out=[]
    def rd(f): return [l.rstrip('\n').split('\t') for l in open(Q+'/'+f,encoding='utf-8').read().splitlines()[1:] if l.strip()]
    for r in rd('question_set_25.tsv'): out.append(('s25',r[0],[c for c in r[1].split('||') if c.strip()],r[2].split(';')))
    for r in rd('question_set_20_complex.tsv'): out.append(('c20',r[0],[c for c in r[1].split('|') if c.strip()],r[2].split(';')))
    s50={r[0]:r for r in rd('question_set_50.tsv')}
    for r in rd('question_set_50_rewrites.tsv'):
        if r[0] in s50: out.append(('s50',r[0],[c for c in r[1].split('||') if c.strip()],s50[r[0]][1].split(';')))
    for r in rd('question_set_40_symptoms.tsv'):
        if len(r)>=3: out.append(('s40',r[0],[r[1]],r[2].split(';')))
    for r in [l.rstrip('\n').split('\t') for l in open(os.path.join(os.path.dirname(os.path.abspath(__file__)),'question_set_36_hybrid.tsv'),encoding='utf-8').read().splitlines()[1:] if l.strip()]: out.append(('h36',r[0],[c for c in r[1].split('|') if c.strip()],r[2].split(';')))
    return out

BOIL=re.compile(r"^(what|how|when|which)\s+(should|can|to|do|does|is|are|must)\s+(an?\s+asha\s+|asha\s+|be\s+|i\s+|the\s+asha\s+)?(do\s+|done\s+|given\s+)?(when\s+|if\s+|for\s+|about\s+|in\s+)?(an?\s+|the\s+)?",re.I)
def strip(c): return BOIL.sub("",c.strip()).rstrip("?. ").strip() or c
