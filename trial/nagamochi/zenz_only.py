# 今の zenz-bridge を、作りはそのままで新しい llama.cpp の関数名に合わせる
import os
p=os.path.join(os.path.dirname(os.path.abspath(__file__)),'../../native/zenz-bridge/kanae_zenz.cc');s=open(p).read()
for a,b in (('llama_kv_cache_clear(context.get())','llama_memory_clear(llama_get_memory(context.get()), true)'),
 ('llama_kv_cache_seq_rm(context.get(), ','llama_memory_seq_rm(llama_get_memory(context.get()), '),
 ('llama_kv_cache_seq_cp(context, ','llama_memory_seq_cp(llama_get_memory(context), '),
 ('llama_kv_cache_seq_rm(context, ','llama_memory_seq_rm(llama_get_memory(context), '),
 ('  params.n_seq_max = kMaxCandidates + 1;\n','  params.n_seq_max = kMaxCandidates + 1;\n  params.kv_unified = true;\n')):
    assert a in s,a; s=s.replace(a,b)
import sys;open(sys.argv[1],'w').write(s)
