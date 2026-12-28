package cargotest;
import java.util.*;import java.nio.file.*;
import net.minecraft.core.*;import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.commands.Commands;import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.*;import net.minecraft.world.level.*;import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;import net.minecraft.world.entity.item.*;import net.minecraft.world.phys.AABB;
import net.minecraft.world.Container;
import net.neoforged.fml.common.Mod;import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.event.RegisterCommandsEvent;import net.neoforged.neoforge.event.tick.ServerTickEvent;
@Mod("cargotest") public class K{
 static class Site{BlockPos c;Block b;int t=-1;int put;String how="";}
 static final Set<String> NS=Set.of("thaumaturge","thaumcraft","create_thaumaturgy","thaumaturgictinkerer","twilightforest","ironchest");static Deque<Block> q=new ArrayDeque<>();static List<Site> sites=new ArrayList<>();static List<String> out=new ArrayList<>();
 static int dia(String s){int n=0;var m=java.util.regex.Pattern.compile("\\{[^{}]*minecraft:diamond\"[^{}]*\\}").matcher(s);while(m.find()){var g=java.util.regex.Pattern.compile("(?:count|Count|amount):(\\d+)").matcher(m.group());n+=g.find()?Integer.parseInt(g.group(1)):1;}return n;}
 public K(){NeoForge.EVENT_BUS.addListener(K::more);NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent e)->e.getDispatcher().register(Commands.literal("cargo").executes(c->{var l=c.getSource().getServer().overworld();out.clear();q.clear();sites.clear();
  for(var b:BuiltInRegistries.BLOCK) if(b.defaultBlockState().hasBlockEntity()&&NS.contains(BuiltInRegistries.BLOCK.getKey(b).getNamespace())) q.add(b);
  for(int i=0;i<16;i++){var s=new Site();s.c=new BlockPos(1000+i*48,-59,1000);sites.add(s);for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)l.setChunkForced((s.c.getX()>>4)+x,(s.c.getZ()>>4)+z,true);}return 1;})));
  NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e)->{var l=e.getServer().overworld();for(var s:sites)try{step(l,s);}catch(Throwable x){out.add("EXC "+BuiltInRegistries.BLOCK.getKey(s.b)+" "+x);s.t=-1;}
   if(!sites.isEmpty()&&q.isEmpty()&&sites.stream().allMatch(s->s.t<0)){sites.clear();try{Files.write(Path.of("cargo-result.txt"),out);}catch(Exception x){}}});}
static Iterable<BlockPos> R(){return BlockPos.betweenClosed(70,-63,70,150,-20,150);}
 static void more(RegisterCommandsEvent e){
 e.getDispatcher().register(Commands.literal("stock").executes(c->{var l=c.getSource().getServer().overworld();for(var p:R())if(l.getBlockState(p).hasBlockEntity()){var h=l.getCapability(Capabilities.ItemHandler.BLOCK,p,null);if(h!=null)h.insertItem(0,new ItemStack(Items.DIAMOND,7),false);for(var d:Direction.values()){var g=l.getCapability(Capabilities.EnergyStorage.BLOCK,p,d);if(g!=null)g.receiveEnergy(1000000,false);}}return 1;}));
 e.getDispatcher().register(Commands.literal("sum").executes(c->{var l=c.getSource().getServer().overworld();int in=0,dr=0,air=0;long en=0;var cnt=new TreeMap<String,Integer>();for(var p:R())if(l.getBlockState(p).hasBlockEntity()){var be=l.getBlockEntity(p);if(be!=null){in+=dia(be.saveWithoutMetadata(l.registryAccess()).toString());cnt.merge(BuiltInRegistries.BLOCK.getKey(l.getBlockState(p).getBlock()).getPath(),1,Integer::sum);var g=l.getCapability(Capabilities.EnergyStorage.BLOCK,p,null);if(g!=null)en+=g.getEnergyStored();}}
  for(var x:l.getAllEntities()){if(x instanceof ItemEntity i){if(i.getItem().is(Items.DIAMOND))dr+=i.getItem().getCount();else dr+=dia(ItemStack.CODEC.encodeStart(l.registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE),i.getItem()).result().map(Object::toString).orElse(""));}if(x instanceof FallingBlockEntity f&&f.blockData!=null)air+=dia(f.blockData.toString());}
  String r="inside="+in+" air="+air+" dropped="+dr+" energy="+en+" "+cnt;c.getSource().sendSuccess(()->net.minecraft.network.chat.Component.literal(r),false);return 1;}));}
 static void clear(ServerLevel l,Site s){for(var p:BlockPos.betweenClosed(s.c.offset(-14,-1,-14),s.c.offset(14,16,14))){boolean f=p.getY()==s.c.getY()-1;var st=f?Blocks.BEDROCK.defaultBlockState():Blocks.AIR.defaultBlockState();if(l.getBlockState(p)!=st){l.removeBlockEntity(p);l.setBlock(p,st,2);}}
  for(var x:l.getEntitiesOfClass(net.minecraft.world.entity.Entity.class,new AABB(s.c).inflate(20)))x.discard();}
 static void step(ServerLevel l,Site s){
  if(s.t<0){if(q.isEmpty())return;s.b=q.poll();s.t=0;s.put=0;clear(l,s);l.setBlock(s.c,s.b.defaultBlockState(),3);return;}
  s.t++;
  if(s.t==3){var be=l.getBlockEntity(s.c);if(be==null){out.add("NOBE "+BuiltInRegistries.BLOCK.getKey(s.b));s.t=-1;return;}
   var d=new ItemStack(Items.DIAMOND,7);
   for(int k=-1;k<6&&s.put==0;k++){var h=l.getCapability(Capabilities.ItemHandler.BLOCK,s.c,k<0?null:Direction.from3DDataValue(k));if(h!=null)for(int i=0;i<h.getSlots()&&s.put==0;i++){int r=h.insertItem(i,d.copy(),false).getCount();s.put=7-r;}}
   if(s.put==0&&be instanceof Container c&&c.getContainerSize()>0){c.setItem(0,d);if(!c.getItem(0).isEmpty())s.put=c.getItem(0).getCount();}
   be.setChanged();s.put=dia(be.saveWithoutMetadata(l.registryAccess()).toString());}
  if(s.t==5)l.explode(null,s.c.getX()+1.6,s.c.getY()+.3,s.c.getZ()+.5,5f,Level.ExplosionInteraction.TNT);
  if(s.t==6)s.how=l.getEntitiesOfClass(FallingBlockEntity.class,new AABB(s.c).inflate(20)).isEmpty()?(l.getBlockState(s.c).is(s.b)?"STAYED":"NORMAL"):"FLEW";
  if(s.t==110){int land=0,in=0,item=0,dr=0;for(var p:BlockPos.betweenClosed(s.c.offset(-14,-1,-14),s.c.offset(14,16,14)))if(l.getBlockState(p).is(s.b)){land++;var be=l.getBlockEntity(p);if(be!=null)in+=dia(be.saveWithoutMetadata(l.registryAccess()).toString());}
   for(var i:l.getEntitiesOfClass(ItemEntity.class,new AABB(s.c).inflate(20))){if(i.getItem().is(Items.DIAMOND))dr+=i.getItem().getCount();else{item++;dr+=dia(ItemStack.CODEC.encodeStart(l.registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE),i.getItem()).result().map(Object::toString).orElse(""));}}
   out.add(s.how+" "+BuiltInRegistries.BLOCK.getKey(s.b)+" put="+s.put+" landed="+land+" inside="+in+" items="+item+" dropped="+dr);clear(l,s);s.t=-1;}
 }}
