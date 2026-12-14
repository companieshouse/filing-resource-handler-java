"""Generates Pact_Contract_Testing.pptx. Usage: pip install python-pptx && python3 build_pact_deck.py"""
from pptx import Presentation
from pptx.util import Inches, Pt
from pptx.dml.color import RGBColor
from pptx.enum.shapes import MSO_SHAPE
from pptx.enum.text import PP_ALIGN, MSO_ANCHOR

NAVY=RGBColor(0x0B,0x2E,0x4F); TEAL=RGBColor(0x00,0x7C,0x89); GREY=RGBColor(0x44,0x44,0x44)
LIGHT=RGBColor(0xEE,0xF3,0xF7); GREEN=RGBColor(0x2E,0x7D,0x32); RED=RGBColor(0xC6,0x28,0x28); WHITE=RGBColor(255,255,255)
p=Presentation(); p.slide_width=Inches(13.333); p.slide_height=Inches(7.5)
BL=p.slide_layouts[6]

def box(s,x,y,w,h,fill=None,line=None,shape=MSO_SHAPE.RECTANGLE):
    b=s.shapes.add_shape(shape,Inches(x),Inches(y),Inches(w),Inches(h))
    if fill: b.fill.solid(); b.fill.fore_color.rgb=fill
    else: b.fill.background()
    if line: b.line.color.rgb=line; b.line.width=Pt(1.5)
    else: b.line.fill.background()
    b.shadow.inherit=False
    return b

def text(s,x,y,w,h,lines,size=20,color=GREY,bold=False,align=PP_ALIGN.LEFT,anchor=MSO_ANCHOR.TOP,font=None):
    tb=s.shapes.add_textbox(Inches(x),Inches(y),Inches(w),Inches(h)); tf=tb.text_frame; tf.word_wrap=True; tf.vertical_anchor=anchor
    if isinstance(lines,str): lines=[lines]
    for i,l in enumerate(lines):
        para=tf.paragraphs[0] if i==0 else tf.add_paragraph()
        b=bold; c=color; sz=size; lvl=0
        if isinstance(l,tuple): l,opts=l; b=opts.get('bold',b); c=opts.get('color',c); sz=opts.get('size',sz); lvl=opts.get('lvl',0)
        r=para.add_run(); r.text=l; r.font.size=Pt(sz); r.font.bold=b; r.font.color.rgb=c; r.font.name=font or 'Calibri'
        para.alignment=align; para.space_after=Pt(8); para.level=lvl
    return tb

def shape_text(b,t,size=18,color=WHITE,bold=True):
    tf=b.text_frame; tf.word_wrap=True; tf.vertical_anchor=MSO_ANCHOR.MIDDLE
    for i,l in enumerate(t.split('\n')):
        para=tf.paragraphs[0] if i==0 else tf.add_paragraph(); para.alignment=PP_ALIGN.CENTER
        r=para.add_run(); r.text=l; r.font.size=Pt(size); r.font.color.rgb=color; r.font.bold=bold if i==0 else False; r.font.name='Calibri'

def arrow(s,x,y,w,h=0.5,fill=TEAL):
    a=box(s,x,y,w,h,fill,shape=MSO_SHAPE.RIGHT_ARROW); return a

n=[0]
def slide(title,sub=None):
    s=p.slides.add_slide(BL); n[0]+=1
    box(s,0,0,13.333,1.1,NAVY)
    text(s,0.5,0.18,12,0.8,title,32,WHITE,True)
    if sub: text(s,0.5,1.2,12.3,0.6,sub,18,TEAL,True)
    text(s,12.3,7.0,0.9,0.4,str(n[0]),12,GREY,align=PP_ALIGN.RIGHT)
    return s

def bullets(s,items,x=0.6,y=1.9,w=12.1,h=5,size=22):
    text(s,x,y,w,h,[('•  '+i if not i.startswith('   ') else '      – '+i.strip(),{'size':size if not i.startswith('   ') else size-3}) for i in items],size)

def table(s,rows,y,h,widths,red_marker=None):
    t=s.shapes.add_table(len(rows),len(widths),Inches(0.6),Inches(y),Inches(sum(widths)),Inches(h)).table
    for i,wd in enumerate(widths): t.columns[i].width=Inches(wd)
    for r,row in enumerate(rows):
        for c,v in enumerate(row):
            cell=t.cell(r,c); cell.text=v; run=cell.text_frame.paragraphs[0].runs[0]
            run.font.size=Pt(17); run.font.bold=(r==0 or c==0)
            run.font.color.rgb=WHITE if r==0 else (RED if red_marker and red_marker in v else GREY)
            cell.fill.solid(); cell.fill.fore_color.rgb=NAVY if r==0 else (LIGHT if r%2 else WHITE)

# 1 Title
s=p.slides.add_slide(BL); n[0]+=1
box(s,0,0,13.333,7.5,NAVY); box(s,0,4.6,13.333,0.08,TEAL)
text(s,0.8,2.0,11.7,1.3,'Contract Testing with Pact',48,WHITE,True)
text(s,0.8,3.3,11.7,1.0,'filing-resource-handler-java  ↔  transaction-api',26,RGBColor(0xB3,0xD9,0xE0))
text(s,0.8,4.9,11.7,0.6,'Companies House  ·  CC-3451',18,WHITE)

# 2 Agenda
s=slide('Agenda')
bullets(s,['The problem with testing services in isolation','Consumer-driven contracts','How Pact works: consumer side and provider side','The Pact Broker and can-i-deploy','What Pact catches, and what it doesn\'t','Lessons from the api-sdk-java PATCH bug','Live demo'],size=24)

# 3 Problem
s=slide('The problem','Each team tests against its own assumptions about the other')
box(s,0.6,2.0,5.4,2.6,LIGHT,TEAL); text(s,0.8,2.1,5.0,2.4,[('filing-resource-handler-java',{'bold':True,'color':NAVY}),'Tests against WireMock stubs of transaction-api',('✅ green',{'color':GREEN,'bold':True})],20)
box(s,7.3,2.0,5.4,2.6,LIGHT,TEAL); text(s,7.5,2.1,5.0,2.4,[('transaction-api',{'bold':True,'color':NAVY}),'Tests its own controllers and services',('✅ green',{'color':GREEN,'bold':True})],20)
b=box(s,3.2,5.0,6.9,1.3,RED,shape=MSO_SHAPE.ROUNDED_RECTANGLE); shape_text(b,'Provider renames a field  →  both suites stay green\n…and it breaks in a shared environment or in production',18)
text(s,0.6,6.5,12,0.5,'End-to-end environments catch it, but late, slowly and unreliably.',16,GREY)

# 4 CDC
s=slide('Consumer-driven contracts','The consumer writes down exactly what it needs')
bullets(s,['The consumer records in a test: "I send this request, and I need this response"','That record is the contract, or pact (a JSON file)','It covers only what the consumer actually uses, not the whole API','The provider must keep honouring every published pact','   So the provider knows exactly what it can and can\'t change','Neither side needs the other running: tests run at unit-test speed'])

# 5 How Pact works
s=slide('How Pact works','Two halves joined by a pact file')
box(s,0.4,1.9,5.6,4.9,LIGHT,TEAL); text(s,0.6,2.0,5.2,0.5,'1. Consumer test',22,NAVY,True)
text(s,0.6,2.6,5.2,4.1,['Define the interaction: provider state, request, expected response','Pact starts a mock provider','The real client code calls the mock','If the request matches, the test passes and the pact JSON is written'],18)
b=box(s,6.15,3.6,1.05,1.3,NAVY,shape=MSO_SHAPE.FLOWCHART_DOCUMENT); shape_text(b,'pact\n.json',14)
box(s,7.35,1.9,5.6,4.9,LIGHT,TEAL); text(s,7.55,2.0,5.2,0.5,'2. Provider verification',22,NAVY,True)
text(s,7.55,2.6,5.2,4.1,['Fetch the pact','Set up the provider state with @State (e.g. "a transaction 987654 exists")','Replay each request against the real controller','Compare the real response with the contract'],18)

# 6 Example
s=slide('Example: one interaction','From TransactionApiGetTransactionContractTest')
box(s,0.6,1.9,7.4,4.8,RGBColor(0x1E,0x1E,0x1E))
text(s,0.8,2.0,7.0,4.6,['builder','  .given("a closed transaction 987654 exists")','  .uponReceiving("a GET for a closed transaction")','  .path("/private/transactions/987654")','  .method("GET")','.willRespondWith()','  .status(200)','  .body(transactionJson, "application/json")'],16,RGBColor(0xD4,0xD4,0xD4),font='Consolas')
text(s,8.4,2.0,4.5,4.7,[('given',{'bold':True,'color':TEAL}),'Provider state the provider must set up',('uponReceiving',{'bold':True,'color':TEAL}),'Name of the interaction',('request',{'bold':True,'color':TEAL}),'What the consumer sends',('response',{'bold':True,'color':TEAL}),'What the consumer relies on'],18)

# 7 Broker
s=slide('The Pact Broker','The shared store that connects both sides')
steps=[('Consumer\npublishes pact',0.5),('Provider\nverifies',3.7),('Broker records\nthe matrix',6.9),('can-i-deploy\nyes / no',10.1)]
for t,x in steps:
    b=box(s,x,2.2,2.7,1.5,TEAL,shape=MSO_SHAPE.ROUNDED_RECTANGLE); shape_text(b,t,18)
for x in (3.22,6.42,9.62): arrow(s,x,2.7,0.45)
bullets(s,['Publish: the consumer uploads its pact with its version and branch','Verify: the provider downloads pacts and uploads results with its version','Matrix: which consumer version works with which provider version','can-i-deploy: "Is my version compatible with what\'s already in this environment?"','record-deployment: tells the broker what is now live'],y=4.1,size=19)

# 8 catches
s=slide('What Pact catches, and what it doesn\'t')
box(s,0.5,1.5,6.0,5.4,RGBColor(0xE8,0xF5,0xE9),GREEN); text(s,0.7,1.6,5.6,0.5,'✅ Catches: API disagreements',22,GREEN,True)
text(s,0.7,2.3,5.6,4.5,['•  Wrong path, method, headers or query','•  Renamed, removed or retyped fields','•  Changed status codes','•  Provider rejecting what the consumer really sends (new validation, new consumes)','•  Provider changes that would break a deployed consumer'],18)
box(s,6.85,1.5,6.0,5.4,RGBColor(0xFF,0xEB,0xEE),RED); text(s,7.05,1.6,5.6,0.5,'❌ Doesn\'t catch',22,RED,True)
text(s,7.05,2.3,5.6,4.5,['•  Business logic (the shape is right, the value is wrong)','•  Data, persistence and performance problems','•  Bugs entirely inside one side','•  Anything the test bypasses (hand-built requests)','•  Fields nobody put in a pact'],18)

# 9 Case study
s=slide('Case study: the api-sdk-java PATCH bug','Would Pact have helped?')
bullets(s,['api-sdk-java 7.2.8 (#475) sent PATCH with application/json instead of application/merge-patch+json','transaction-api only accepts merge-patch+json, so it returned 415','The bug was inside our own dependency, not a disagreement with the provider','   A strict integration test through the real SDK, asserting Content-Type, catches it','   Pact catches it too, but on the consumer side, before any pact is published','Our existing tests missed it because they hand-built the request and never checked the header'],size=20)
b=box(s,1.5,5.9,10.3,0.9,NAVY,shape=MSO_SHAPE.ROUNDED_RECTANGLE); shape_text(b,'Lesson: tests must go through the same HTTP client as production',20)

# 10 Integration vs Pact
s=slide('Integration tests vs Pact')
table(s,[(' ','Integration test (WireMock)','Pact'),('Checks what we send','✅','✅'),('Rules come from','Our assumptions','The contract, verified by the provider'),('Catches provider changes','❌ mocks stay stale',"✅ in the provider's build"),('Blocks a bad deployment','❌','✅ can-i-deploy'),('Best for','Bugs inside our service','Disagreements between services')],1.7,4.5,[3.6,4.0,4.5])

# 11 Our tests
s=slide('Our contract tests','filing-resource-handler-java → transaction-api')
table(s,[('Consumer test','Interaction','Provider result'),('GetTransactionContractTest','GET closed transaction → 200','✅ verified'),('CostContractTest','PATCH filing with no empty cost → 204','✅ regression guard'),('ResourceLinksContractTest','PATCH resource with links → 204','✅ verified'),('ResourceLinksContractTest','PATCH resource without links → 204','❌ provider returns 500')],1.9,3.5,[3.9,5.0,3.2],red_marker='❌')
text(s,0.6,5.7,12.1,1.2,'Request bodies are generated from the real api-sdk-java models, so an SDK change flows straight into the contract and is checked by the provider.',18,GREY)

# 12 Demo
s=slide('Live demo','./pact-demo.sh in transactions.api.ch.gov.uk, with the broker open')
box(s,0.5,1.9,6.0,4.9,RGBColor(0xE8,0xF5,0xE9),GREEN); text(s,0.7,2.0,5.6,0.5,'Run 1: ./pact-demo.sh',22,GREEN,True)
text(s,0.7,2.7,5.6,4.0,['1. Consumer pact published','2. Provider replays it against the real controller','3. Result published: verified','4. can-i-deploy → SAFE'],19)
box(s,6.85,1.9,6.0,4.9,RGBColor(0xFF,0xEB,0xEE),RED); text(s,7.05,2.0,5.6,0.5,'Run 2: ./pact-demo.sh broken',22,RED,True)
text(s,7.05,2.7,5.6,4.0,['1. Consumer now expects resource_kind','2. Provider still returns kind','3. Verification fails: red in the matrix','4. can-i-deploy → NOT safe','Each team\'s own tests were green; only the contract caught it'],19)

# 13 Takeaways
s=slide('Key takeaways')
bullets(s,['Pact turns "I hope the other service still works the way I think" into a versioned, automatically checked agreement','Contracts are generated by tests, not hand-written','Consumer tests must go through the real client stack','Pact covers disagreements between services; integration tests still cover bugs inside one','With the broker and can-i-deploy, an incompatible release is blocked before it reaches an environment'],size=22)

# 14 Next steps / Q&A
s=slide('Next steps and questions')
bullets(s,['Run the broker in shared infrastructure, not locally','Publish pacts from CI on every consumer build','Verify pacts in transaction-api CI and publish results','Add can-i-deploy and record-deployment to the release pipelines','Extend contracts to other transaction-api consumers'],size=22)
text(s,0.6,5.9,12.1,0.9,'Questions?',36,NAVY,True,PP_ALIGN.CENTER)

p.save('Pact_Contract_Testing.pptx'); print(f'Saved Pact_Contract_Testing.pptx ({n[0]} slides)')
