import json,re,os,sys
exec(open('strat.py').read().split("sets=sys.argv")[0])
n=0
for p in P:
    if p['set']!='h36': continue
    n+=1; sl=shortlist(p)
    print(f"\n### {n}. {p['o']}  | concerns: {p['cs']}")
    for r,(i,c) in enumerate(sl):
        t=re.sub(r'\s+',' ',T[i]); src=M[i].split('|')
        print(f"  {r+1}[c{c+1}] {src[0][:45]} {src[1]} :: {t[:230]}")
