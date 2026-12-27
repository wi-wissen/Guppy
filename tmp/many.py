import subprocess,sys,time,tempfile,shutil,os,threading
script,seconds=sys.argv[2],int(sys.argv[3]); lock=threading.Lock(); T=[]; slow=[]
def work(k):
    end=time.time()+seconds
    while time.time()<end:
        d=tempfile.mkdtemp(dir=sys.argv[1]); log=open(d+'/log','wb'); t=time.time()
        p=subprocess.Popen(['python3',script,os.environ['GOLDFISH_OS'],d,f'127.0.0.{k}','','','r12-01'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=log)
        r=p.stdout.readline(); t=time.time()-t; p.stdin.close(); p.wait()
        text=open(d+'/log').read()
        with lock:
            T.append(t)
            if t>8 or not r:
                slow.append((round(t,1),text[-3500:]))
        shutil.rmtree(d)
ts=[threading.Thread(target=work,args=(k,)) for k in range(11,17)]; [t.start() for t in ts]; [t.join() for t in ts]
T.sort(); print(len(T),'starts, median',round(T[len(T)//2],2),'max',[round(x,1) for x in T[-4:]],'slow',len(slow))
for s in slow[:2]: print(s[0]); print(s[1])
