exec(open('miss.py').read().split("for p in P:")[0])
import sys
for p in P:
    if p['o'].startswith(sys.argv[1]):
        for v in 'AB':
            print('==',v)
            for i in choose(p,p[v],'mean',6): print(f"  {M[i][:40]:40s} o={C[(p['o'],i)]:.1f} c={C[(p['cs'][0],i)]:.1f} | {T[i][:150]!r}")
        print('BM25 hits in B pool not in A:',[M[i][:30] for i in p['B'] if i not in p['A']])
