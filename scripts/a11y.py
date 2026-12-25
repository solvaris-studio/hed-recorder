"""Prints what a screen reader would trip on in the screen that is open now.

usage: a11y.py <port>
Needs the debug build on an emulator. The dump fails while something moves on the screen, so pause a recording or the player first.
Every label on the screen is printed, so use test data only. It prints:
1. what can be pressed and has no words
2. what can be pressed and is smaller than 48 by 48 dp, apart from what the edge of the screen or of a list cuts
3. words that more than one button has
4. what can be pressed and does not say what kind of thing it is (a tab does not say it in the dump, so look before changing)
5. all the words, in the order of the dump, which is close to the order they are read in
Android may report a touch area that is larger than what is drawn, so look at the screen too.
"""
import subprocess,sys,re,os
import xml.etree.ElementTree as E
sys.stdout.reconfigure(encoding='utf-8')
port=sys.argv[1]
adb=os.environ['LOCALAPPDATA']+'/Android/Sdk/platform-tools/adb.exe'
def sh(*a): return subprocess.run([adb,'-s','emulator-'+port]+list(a),capture_output=True).stdout.decode('utf8','replace')
x=sh('exec-out','uiautomator','dump','/dev/tty')
if '</hierarchy>' not in x: sys.exit('the dump failed: '+x.strip())
root=E.fromstring(x[x.find('<?xml'):x.rfind('</hierarchy>')+12])
density=int(re.findall(r'\d+',sh('shell','wm','density'))[-1])/160 # the last one is the override, where there is one
nodes=list(root.iter('node'))
parent={c:p for p in root.iter() for c in p}
def box(n): return tuple(map(int,re.findall(r'-?\d+',n.get('bounds'))))
wide=max(box(n)[2] for n in nodes); high=max(box(n)[3] for n in nodes)
def pressable(n): return n.get('clickable')=='true' or n.get('long-clickable')=='true'
def own(n): return (n.get('content-desc') or n.get('text') or '').strip()
def words(n): return own(n) or ', '.join(filter(None,(words(c) for c in n if not pressable(c))))
def cut(n,side):
    """Touches the edge of the screen or of a list, on the two sides of one direction: 0 across, 1 down."""
    edges=[(0,0,wide,high)]
    p=parent.get(n)
    while p is not None:
        if p.get('scrollable')=='true': edges.append(box(p))
        p=parent.get(p)
    b=box(n)
    return any(b[side]<=e[side] or b[side+2]>=e[side+2] for e in edges)
def where(n):
    a,b,c,d=box(n); return f'{round((c-a)/density)}x{round((d-b)/density)} dp at {n.get("bounds")}'
kinds={'android.widget.'+k for k in ('Button','ImageButton','Switch','CheckBox','RadioButton','ToggleButton','EditText','SeekBar','Spinner')}
pressed=[n for n in nodes if pressable(n)]
print('1. no words')
for n in pressed:
    if not any(own(d) for d in n.iter('node')): print('  ',where(n))
print('2. smaller than 48 dp')
for n in pressed:
    a,b,c,d=box(n)
    if (c-a)/density<47.5 and not cut(n,0) or (d-b)/density<47.5 and not cut(n,1): print('  ',where(n),words(n))
print('3. the same words')
said={}
for n in pressed:
    if words(n): said.setdefault(words(n),[]).append(n)
for w,of in said.items():
    if len(of)>1: print('  ',len(of),'times:',w)
print('4. no kind')
for n in pressed:
    # For a row with more than one thing in it, the kind may be on a child that Compose adds for it.
    if not any(m.get('class') in kinds for m in [n]+list(n)): print('  ',where(n),words(n))
print('5. all the words')
for n in nodes:
    if own(n): print('  ',own(n))
