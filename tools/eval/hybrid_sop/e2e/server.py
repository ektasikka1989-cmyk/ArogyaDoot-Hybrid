"""Laptop stand-in for the phone: the app's E5 + BM25 (RRF) lane, the app's re-ranker, and Gemma 3n E2B (stand-in for
Gemini Nano, 4096-token engine). Same assets as E:\\Arogyadoot-Gemini\\app\\src\\main\\assets. JSON over HTTP on 127.0.0.1."""
import sys,os,json,re,math,sqlite3,collections,threading,time,hashlib
HERE=os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0,os.path.join(HERE,'..','per_problem'))   # the app's E5 / BM25 / re-ranker helpers
os.environ.setdefault('AUDIT_WORK',os.path.join(HERE,'work'))
import numpy as np
from http.server import ThreadingHTTPServer,BaseHTTPRequestHandler
import emb, rr, common, llm
import common as _c
A=_c.A+'/guide/ASHA_Health_Guide_v2.db'
db=sqlite3.connect(A,check_same_thread=False)
src={r[0]:r[1:] for r in db.execute("select source_name,title,authority,source_url,document_status,publication_date,effective_date from knowledge_sources")}
rows=list(db.execute("select chunk_id,doc_id,source_name,page_number,locator,heading_context,content,embedding from procurement_chunks order by id"))
E=np.stack([np.frombuffer(r[7],dtype='<f4') for r in rows])
# running headers: a heading on >= 8 distinct pages of one document (GenericKnowledgePackRepository.runningHeadingPages)
pages=collections.defaultdict(set)
for r in rows:
    if r[5]: pages[(r[1],r[5])].add(r[3])
running={k for k,v in pages.items() if len(v)>=8}
TXT=[((r[5] or '').strip()+'\n'+(r[6] or '').strip()).strip() for r in rows]
bm=common.BM25(TXT)
def source(i,score):
    r=rows[i]; s=src.get(r[2],(None,)*6); h=r[5] or ''; run=(r[1],h) in running
    content=r[6] or ''
    if run and h and content.startswith(h): content=content[len(h):].lstrip() or r[6]
    return dict(chunkId=r[0],docId=r[1],title=s[0] or r[2] or r[1],page=r[3],locator=r[4] or '',heading='' if run else h,
                passage=content,url=s[2] or '',authority=s[1] or '',documentStatus=s[3] or '',publicationDate=s[4] or '',effectiveDate=s[5] or '',score=float(score))
def retrieve(q):
    v=emb.embed(['query: '+q.strip()])[0]; s=E@v; d=list(np.argsort(-s)[:20])
    lex=bm.search(q,20); sc={}
    for L in (d,lex):
        for k,i in enumerate(L): sc[int(i)]=sc.get(int(i),0)+1/(60+k+1)
    fused=[i for i,_ in sorted(sc.items(),key=lambda x:-x[1])[:10]]
    return dict(sources=[source(i,s[i]) for i in fused],best=float(s[d[0]]))
def rerank(pairs):
    out=[]
    for k in range(0,len(pairs),8):
        b=pairs[k:k+8]; out+= [float(x) for x in rr.score_rows([rr_ids(q,p) for q,p in b])]
    return out
def rr_ids(q,p):
    a=rr.tk.encode(rr.col(q),add_special_tokens=False).ids[:64]; room=320-len(a)-4
    b=rr.tk.encode(rr.col(p),add_special_tokens=False).ids[:room]; return [0]+a+[2,2]+b+[2]
CACHE=os.path.join(os.environ['AUDIT_WORK'],'gen_cache.json')
cache=json.load(open(CACHE)) if os.path.exists(CACHE) else {}
lock=threading.Lock()
def gen(prompt,mx):
    key=hashlib.sha1((str(mx)+'\0'+prompt).encode()).hexdigest()
    with lock:
        if key in cache: return dict(text=cache[key]['t'],ms=cache[key]['ms'],cached=True)
        t=time.time(); text=llm.gen(prompt,min(int(mx),1024)); ms=int((time.time()-t)*1000)
        cache[key]={'t':text,'ms':ms}; json.dump(cache,open(CACHE+'.tmp','w')); os.replace(CACHE+'.tmp',CACHE)
        return dict(text=text,ms=ms,cached=False)
class H(BaseHTTPRequestHandler):
    def log_message(self,*a): pass
    def do_POST(self):
        body=json.loads(self.rfile.read(int(self.headers['Content-Length'])) or b'{}')
        try:
            if self.path=='/retrieve': out=retrieve(body['q'])
            elif self.path=='/rerank': out=dict(scores=rerank(body['pairs']))
            elif self.path=='/gen': out=gen(body['prompt'],body['max'])
            else: out={}
            code=200
        except Exception as e:
            out=dict(error=f'{type(e).__name__}: {e}'); code=500; print('ERROR',self.path,out['error'][:300],flush=True)
        b=json.dumps(out,ensure_ascii=False).encode(); self.send_response(code); self.send_header('Content-Type','application/json'); self.send_header('Content-Length',str(len(b))); self.end_headers(); self.wfile.write(b)
llm.engine()
print('ready',flush=True)
ThreadingHTTPServer(('127.0.0.1',8765),H).serve_forever()
