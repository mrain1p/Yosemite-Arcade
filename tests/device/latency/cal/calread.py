import sys,glob,re,statistics as st,os
run,res=sys.argv[1],sys.argv[2]; busy=len(sys.argv)>3
ev=[(int(m.group(1)),int(m.group(2))) for m in (re.search(r'event (\d+) got (\d+)',l) for l in open(os.path.join(run,'cal.txt'))) if m]
def sf():
    out={}; per=0
    for f in glob.glob(os.path.join(run,'sf-*.txt')):
        L=open(f).read().splitlines()
        if not L: continue
        for l in L[1:]:
            c=l.split()
            if len(c)==3 and 0<int(c[1])<2**62: out[int(c[1])]=1; per=int(L[0].split()[0])
    return sorted(out),per
def gfx():
    out={}; per=0
    for f in glob.glob(os.path.join(run,'gfx*.txt')):
        hdr=None
        for l in open(f):
            c=l.strip().rstrip(',').split(',')
            if c[0]=='Flags': hdr=c; continue
            if hdr and len(c)==len(hdr) and c[0].isdigit() and 'DisplayPresentTime' in hdr:
                t=int(c[hdr.index('DisplayPresentTime')])
                if t>0: out[t]=1; per=int(c[hdr.index('FrameInterval')])
    return sorted(out),per
shown,per=sf(); src='SurfaceFlinger'
if len(shown)<len(ev)//2: shown,per=gfx(); src='gfxinfo DisplayPresentTime'
kit=[]
for l in open(res):
    if l.startswith('delays ms:'): kit=eval(l.split(':',1)[1])
print(open(res).read().strip().splitlines()[-1])
print('frame times from',src,'| presses logged',len(ev),'| frames with a shown time',len(shown),'| refresh ms %.2f'%(per/1e6))
ms=[t/1e6 for t in shown]; true=[]
for e,g in ev:
    after=[i for i,t in enumerate(ms) if t>g and t<g+400]
    if not after: true.append(None); continue
    if busy:   # the press's frame: the last one before the 120 ms rest
        i=next((i for i in after if i+1<len(ms) and ms[i+1]-ms[i]>60),None)
        true.append(None if i is None else ms[i]-e)
    else: true.append(ms[after[0]]-e)
f=lambda v:'median %.1f (p10 %.1f, p90 %.1f, n=%d)'%(st.median(v),sorted(v)[len(v)//10],sorted(v)[len(v)*9//10],len(v))
print('press stamped -> reached the app:',f([g-e for e,g in ev]))
t=[x for x in true if x is not None]
if t: print("press stamped -> picture shown (screen's own time):",f(t))
if len(kit)==len(ev) and t:
    d=[k-x for k,x in zip(kit,true) if x is not None]; print('kit reading minus the true time, per press:',f(d)); print('kit:',f(kit))
else: print('kit presses',len(kit),'(no per-press match)')
