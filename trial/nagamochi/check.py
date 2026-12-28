import ctypes as C,sys,random
lib=C.CDLL(sys.argv[1])
class Lim(C.Structure): _fields_=[('ms',C.c_int32),('stop',C.c_void_p)]
lib.kanae_zenz_open.restype=C.c_void_p;lib.kanae_zenz_open.argtypes=[C.c_char_p,C.c_int]
lib.kanae_zenz_read.argtypes=[C.c_void_p,C.c_char_p,C.c_char_p,C.c_void_p,Lim]
lib.kanae_zenz_score.argtypes=[C.c_void_p,C.c_char_p,C.c_char_p,C.c_char_p,C.c_size_t,C.c_int,C.c_void_p,Lim]
lib.kanae_zenz_write.argtypes=[C.c_void_p,C.c_char_p,C.c_char_p,C.c_size_t,Lim]
lib.kanae_zenz_close.argtypes=[C.c_void_p]
L=Lim(60000,None);T=int(sys.argv[3]) if len(sys.argv)>3 else 4
def op(): 
    h=lib.kanae_zenz_open(sys.argv[2].encode(),T); assert h; return h
def read(h,p,t):
    b=t.encode();g=(C.c_float*(len(b)+1))();assert lib.kanae_zenz_read(h,p.encode(),b,g,L)==1;return list(g)
def score(h,p,x,c,e):
    s=(C.c_float*len(c))();assert lib.kanae_zenz_score(h,p.encode(),x.encode(),'\x1f'.join(c).encode(),len(c),e,s,L)==1;return list(s)
rnd=random.Random(3);K='アイウエオカキクケコサシスセソタチツテト';J='一丁七万丈三上下不与丑世丘丙丞両並中丸'
w=lambda s,a,b:''.join(rnd.choice(s) for _ in range(rnd.randint(a,b)))
h=op();worst=0
base='\uEE02'+w(J,10,30)+'\uEE00';yomi='';ops=0
for step in range(8):
    if rnd.random()<.15: yomi=yomi[:-2]
    else: yomi+=w(K,1,2)
    if not yomi: continue
    p=base+yomi+'\uEE01';seg=[w(J,1,3) for _ in range(rnd.randint(1,4))]
    calls=[('r',(p,''.join(seg)))]
    for i in range(len(seg)): calls.append(('s',(p,''.join(seg[:i]),[w(J,1,4) for _ in range(rnd.randint(2,16))],int(i==len(seg)-1))))
    calls.append(('r',(p,''.join(seg[::-1]))))
    f=op()  # 毎回まっさらな状態で計算した値と比べる
    for k,a in calls:
        fn=read if k=='r' else score
        x=fn(h,*a); lib.kanae_zenz_close(f); f=op(); y=fn(f,*a)
        worst=max(worst,max(abs(i-j) for i,j in zip(x,y)));ops+=1
        # 候補を1つずつ別に採点した値とも比べる
        if k=='s' and ops%3==0:
            for c,v in zip(a[2],x): worst=max(worst,abs(score(f,a[0],a[1],[c],a[3])[0]-v))
    lib.kanae_zenz_close(f)
print('呼び出し',ops,'最大の差',worst)
