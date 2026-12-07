import sys; sys.path.insert(0,__import__("os").path.dirname(__file__))
from load import *
k=10  # 1 s each side
pre=np.array([np.median(v[max(0,i-k):i]) if i>0 else v[0] for i in range(len(v))])
post=np.array([np.median(v[i:i+k]) for i in range(len(v))])
d=post-pre
cand=np.where(np.abs(d)>70)[0]
# group
groups=[]; 
for i in cand:
    if groups and i-groups[-1][-1]<=20: groups[-1].append(i)
    else: groups.append([i])
evt=np.array([e[0] for e in events])
for g in groups:
    i=g[np.argmax(np.abs(d[g]))]
    # rise time: samples from 10% to 90% of step within +-30 samples
    a,b=pre[i],post[i]
    seg=v[max(0,i-30):i+30]
    lo=a+0.1*(b-a); hi=a+0.9*(b-a)
    if b>a: i10=np.argmax(seg>lo); i90=np.argmax(seg>hi)
    else:   i10=np.argmax(seg<lo); i90=np.argmax(seg<hi)
    near=evt[np.argmin(np.abs(evt-t[i]))]; name=[e[1] for e in events if e[0]==near][0]
    print("t=%7.1f  %5.0f -> %5.0f  (%+5.0f mV)  10-90%%: %d samples   nearest event %s at %+.1f s"%(t[i],a,b,b-a,i90-i10,name,t[i]-near))
