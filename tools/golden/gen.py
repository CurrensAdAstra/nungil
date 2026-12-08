import evenhub_pb2 as P
def hx(m): return m.SerializeToString().hex()
out={}
m=P.Main(Cmd=0,MagicRandom=101); c=m.CreateMessage; c.ContainerTotalNum=1; c.widgetId=10000
l=c.ListObject.add(XPosition=0,YPosition=0,Width=280,Height=130,ContainerID=1,ContainerName="hello",IsEventCapture=1)
l.ItemContainer.ItemCount=1; l.ItemContainer.IsItemSelectBorderEn=1; l.ItemContainer.ItemName.append("connecting...")
out['create']=hx(m)
m=P.Main(Cmd=7,MagicRandom=102); r=m.RebuildContainer; r.ContainerTotalNum=1
r.TextObject.add(XPosition=0,YPosition=0,Width=576,Height=288,ContainerID=1,ContainerName="main",IsEventCapture=1,Content="안녕, 눈길\n14:02")
out['rebuildText']=hx(m)
m=P.Main(Cmd=7,MagicRandom=103); r=m.RebuildContainer; r.ContainerTotalNum=1
l=r.ListObject.add(XPosition=0,YPosition=0,Width=576,Height=288,ContainerID=1,ContainerName="list",IsEventCapture=1)
l.ItemContainer.ItemCount=2; l.ItemContainer.IsItemSelectBorderEn=1; l.ItemContainer.ItemName.extend(["하나","two"])
out['rebuildList']=hx(m)
m=P.Main(Cmd=5,MagicRandom=104); u=m.TextUpgrade; u.ContainerID=1; u.ContainerName="main"; u.ContentLength=len("갱신됨"); u.Content="갱신됨"
out['upgrade']=hx(m)
m=P.Main(Cmd=12,MagicRandom=105); m.HeartPacketCmd.Cnt=0; m.HeartPacketCmd.SetInParent()
out['heartbeat']=hx(m)
m=P.Main(Cmd=15,MagicRandom=106); m.AudioCtrCommand.AudoFuncEn=1
out['audioOn']=hx(m)
# incoming events
m=P.Main(Cmd=2,MagicRandom=0); e=m.DevEvent.ListEvent; e.ContainerID=1; e.ContainerName="list"; e.CurrentSelectItemName="two"; e.CurrentSelectItemIndex=1; e.EventType=0
out['evList']=hx(m)
m=P.Main(Cmd=2); m.DevEvent.SysEvent.EventType=3; m.DevEvent.SysEvent.EventSource=2
out['evSysDouble']=hx(m)
m=P.Main(Cmd=2); m.DevEvent.SysEvent.SetInParent()
out['evSysClick']=hx(m)
m=P.Main(Cmd=2); m.DevEvent.TextEvent.ContainerName="main"; m.DevEvent.TextEvent.EventType=2
out['evTextDown']=hx(m)
for k,v in out.items(): print(k,v)
