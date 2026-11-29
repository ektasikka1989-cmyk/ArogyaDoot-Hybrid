import sys,re,sqlite3,os,json
sys.path.insert(0,'/home/claude/sopw/tools/eval/ask_sop_audit'); os.environ.setdefault('AUDIT_WORK','/home/claude/sopw/work')
import common
db=sqlite3.connect('/home/claude/sopw/app/src/main/assets/guide/ASHA_Health_Guide_v2.db')
rows=list(db.execute("select chunk_id,source_name,page_number,heading_context,content from procurement_chunks order by id"))
src={r[0]:r[1] for r in db.execute("select source_name,title from knowledge_sources")}
T=[((r[3] or '')+'\n'+(r[4] or '')) for r in rows]
bm=common.BM25(T)
for q in sys.argv[1:]:
    print('\n=== KB search:',q)
    for i in bm.search(q,6):
        r=rows[i]; print(f"  {r[0]} | {src.get(r[1],r[1])[:38]} p{r[2]} :: {re.sub(r'\s+',' ',r[4])[:260]}")
