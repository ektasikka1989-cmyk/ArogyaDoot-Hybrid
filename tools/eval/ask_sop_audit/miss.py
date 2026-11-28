exec(open('score.py').read().split("V=[")[0])
exec("V=["+open('score.py').read().split("V=[")[1].split("sets=")[0])
import re
for p in P:
    sr=subj(p['o']); ok=lambda t:(sr is None or re.search(sr,t,re.I))
    row=[]
    for name,pk,mode in [('A','A','mean'),('B','B','mean'),('C','C','mean')]:
        ch=choose(p,p[pk],mode,6); txt=[T[i] for i in ch]
        miss=[g for g in p['groups'] if not any(mtc(g,t) and ok(t) for t in txt)]
        row.append(miss)
    if any(row): print(p['set'],p['o'][:70],'| A',row[0],'B',row[1],'C',row[2])
for p in P:
    if '8' in p['o'] and 'bleed' in p['o'].lower(): print('8TH',p['o'],p['cs'],[M[i] for i in choose(p,p['A'],'mean',6)])
