import time,sys,os
from litert_lm import Engine
from litert_lm.interfaces import SamplerConfig, CPU
_e=None
def engine():
    global _e
    if _e is None:
        t=time.time(); _e=Engine(model_path=os.environ.get('GEMMA_MODEL','models/gemma-3n-E2B-it-int4.litertlm'), backend=CPU(), max_num_tokens=8192)
        print(f'engine ready {time.time()-t:.0f}s',file=sys.stderr,flush=True)
    return _e
def gen(prompt, max_out):
    conv=engine().create_conversation(messages=[], sampler_config=SamplerConfig(top_k=1, temperature=0.0), max_output_tokens=int(max_out))
    try:
        r=conv.send_message(prompt)
        a=getattr(r,'content',None) or getattr(r,'text',None) or str(r)
        if isinstance(a,list): a="".join(getattr(c,'text','') or (c.get('text','') if isinstance(c,dict) else '') for c in a)
        if isinstance(a,dict): a=a.get('text') or str(a)
        return a
    finally:
        try: conv.close()
        except Exception: pass
if __name__=='__main__':
    t=time.time(); print(gen("Reply with ONE line: CONCERN: fever in a child", 32)); print(time.time()-t)
    t=time.time(); out=gen("Write 5 short sentences about washing hands. "*20, 200); print(len(out), time.time()-t)
