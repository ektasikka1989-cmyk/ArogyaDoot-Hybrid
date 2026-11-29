import os,re,json,time,pickle,numpy as np,onnxruntime as ort
from tokenizers import Tokenizer
from common import *
tk=Tokenizer.from_file(A+'/reranker/tokenizer.json'); tk.no_truncation(); tk.no_padding()
so=ort.SessionOptions(); so.intra_op_num_threads=2
_s=None
def sess():
    global _s
    if _s is None: _s=ort.InferenceSession(A+'/reranker/model.onnx',so)
    return _s
col=lambda s: re.sub(r'\s+',' ',s).strip()
def ids(q,p):
    a=tk.encode(col(q),add_special_tokens=False).ids[:64]; room=320-len(a)-4
    b=tk.encode(col(p),add_special_tokens=False).ids[:room]
    return [0]+a+[2,2]+b+[2]
CP=EV+'/rrcache.pkl'
def load(): return pickle.load(open(CP,'rb')) if os.path.exists(CP) else {}
def save(C): pickle.dump(C,open(CP+'.tmp','wb')); os.replace(CP+'.tmp',CP)
def score_rows(rows):
    L=max(map(len,rows)); I=np.ones((len(rows),L),dtype=np.int64); Mk=np.zeros_like(I)
    for i,r in enumerate(rows): I[i,:len(r)]=r; Mk[i,:len(r)]=1
    return sess().run(None,{'input_ids':I,'attention_mask':Mk})[0][:,0]
def fill(C,pairs,T,budget):
    t=time.time(); todo=[p for p in pairs if p not in C]
    for k in range(0,len(todo),8):
        b=todo[k:k+8]; s=score_rows([ids(q,T[i]) for q,i in b])
        for p,v in zip(b,s): C[p]=float(v)
        if time.time()-t>budget: break
    return len([p for p in pairs if p not in C])
