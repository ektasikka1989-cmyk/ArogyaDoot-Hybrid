import sys,json,os,numpy as np,onnxruntime as ort
from tokenizers import Tokenizer
from common import *
tk=Tokenizer.from_file(A+'/semantic/tokenizer.json'); tk.enable_truncation(512)
so=ort.SessionOptions(); so.intra_op_num_threads=2
sess=ort.InferenceSession(A+'/semantic/model.onnx',so)
def embed(texts):
    out=[]
    for t in texts:
        e=tk.encode(t); ids=np.array([e.ids],dtype=np.int64); m=np.array([e.attention_mask],dtype=np.int64)
        h=sess.run(None,{'input_ids':ids,'attention_mask':m,'token_type_ids':np.zeros_like(ids)})[0][0]
        v=(h*m[0][:,None]).sum(0)/m.sum(); out.append(v/np.linalg.norm(v))
    return np.array(out)
if __name__=='__main__':
    E,T,M=load_db()
    if sys.argv[1]=='check':
        for i in [5,500,3000]:
            for pre in ['passage: ','']:
                v=embed([pre+T[i]])[0]; print(i,repr(pre),float(v@E[i]))
    else:
        S=load_sets(); S=S+[(a,b,[strip(c) for c in cs],g) for a,b,cs,g in S]; qs=sorted(set([s[1] for s in S]+[c for s in S for c in s[2]]))
        p=EV+'/qemb.json'; C=json.load(open(p)) if os.path.exists(p) else {}
        import time; t=time.time()
        for q in qs:
            if q in C: continue
            C[q]=embed(['query: '+q.strip()])[0].tolist()
            if time.time()-t>140: break
        json.dump(C,open(p,'w')); print(len(C),'/',len(qs))
