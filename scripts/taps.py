"""Taps on words of the open transcript and checks which word lit up, where the player really went, and when the word is really said.

usage: taps.py <port> <recording id> <true times> <how many>
The true times are a file with one word in a line: start in milliseconds, anything, the word, with tabs between.
Needs the debug build on an emulator, the transcript open and nothing else on the screen, and Pillow.
A tap to the left of a short last line plays its last word, and is reported as "not lit" because there is no word under the finger.
"""
import subprocess,sys,re,os,time,json,random,io
import xml.etree.ElementTree as E
from PIL import Image
port,rid,clip,count=sys.argv[1],sys.argv[2],sys.argv[3],int(sys.argv[4])
adb=os.environ['LOCALAPPDATA']+'/Android/Sdk/platform-tools/adb.exe'
def sh(*a): return subprocess.run([adb,'-s','emulator-'+port]+list(a),capture_output=True).stdout
norm=lambda w: re.sub(r'[^\w]','',w)
t=json.loads(sh('exec-out',f'run-as io.github.solvaris_studio.hed cat files/recordings/{rid}/transcript.json'))
words=[(p['words'][i],p['times'][2*i]) for p in t['paragraphs'] for i in range(len(p['words']))]
true=[(norm(l.rstrip('\n').split('\t')[2]),int(l.split('\t')[0])) for l in open(clip,encoding='utf-8')]
true=[x for x in true if x[0]]
import difflib
said={}
for op,i,j,k,l in difflib.SequenceMatcher(None,[x[0] for x in true],[norm(w[0]) for w in words],False).get_opcodes():
    if op=='equal':
        for q in range(j-i): said[k+q]=true[i+q][1]
def boxes():
    x=sh('exec-out','uiautomator','dump','/dev/tty').decode('utf8','replace'); r=E.fromstring(x[x.find('<?xml'):x.rfind('</hierarchy>')+12]); out=[]
    for n in r.iter('node'):
        s=n.get('text') or ''
        if any(s.startswith(' '.join(p['words'][:3])) for p in t['paragraphs']): out.append(tuple(map(int,re.findall(r'-?\d+',n.get('bounds')))))
    return out
random.seed(3); tape=(0x0E,0x56,0x66); done=0; res=[]; lit=0; tries=0
B=boxes()
while done<count and tries<count*2:
    tries+=1
    if tries%12==0: sh('shell','input','swipe','600','1800','600',str(random.choice([1300,2300])),'300'); time.sleep(.6); B=boxes()
    a,b,c,d=random.choice([x for x in B if x[3]-x[1]>50 and max(x[1],960)+40<min(x[3],2060)]); X=random.randint(a+250,c-20); Y=random.randint(max(b,960)+15,min(d,2060)-15)
    sh('logcat','-c'); sh('shell',f'input tap {X} {Y}; input keyevent 127'); time.sleep(.25)
    img=Image.open(io.BytesIO(sh('exec-out','screencap','-p'))).convert('RGB')
    m=re.findall(r'seek (\d+)',sh('logcat','-d','-s','HEDSEEK').decode())
    if not m: continue
    p=int(m[-1]); k=min(range(len(words)),key=lambda i:abs(words[i][1]-p))
    near=[img.getpixel((min(1079,max(0,X+dx)),Y+dy)) for dx in range(-30,31,3) for dy in range(-34,35,4)]
    on=sum(max(abs(q[i]-tape[i]) for i in range(3))<24 for q in near)
    done+=1; lit+=on>30
    if k in said: res.append((abs(p-said[k]),words[k][0],p,said[k]))
    if on<=30: print('not lit',X,Y,words[k][0],p,on)
res.sort(); e=[r[0] for r in res]
print(f'{clip}: {done} taps, the tapped word lit up {lit}, compared {len(e)}: median {e[len(e)//2]} ms, worst {e[-1]} ms, over 300: {sum(x>300 for x in e)}')
