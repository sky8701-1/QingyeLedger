package io.leaf.bills;

import java.io.*;
import java.math.*;
import java.nio.*;
import java.nio.charset.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.model.FileHeader;
import javax.xml.parsers.*;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

final class Bills {
    static final int MB=1024*1024;
    final ArrayList<Book.Row> lines=new ArrayList<>();
    final Map<String,Integer> occurrences=new HashMap<>();
    String platform="";
    int other,bad,closed;
    int localId,created;
    boolean history,budgets;
    final Map<String,Book.Row> historical=new HashMap<>();
    String[] fields;
    int date,party,item,dir,amount,status,order,category;
    long edit=System.currentTimeMillis();
    static byte[] bytes(InputStream in,int limit)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buf=new byte[8192];int n;
        while((n=in.read(buf))!=-1){
            if(out.size()+n>limit)throw new IOException("文件超过大小限制，请缩短账单时间范围");
            out.write(buf,0,n);
        }
        return out.toByteArray();
    }
    static Bills read(File file,char[] password)throws Exception{
        Bills bill=new Bills();
        if(file.length()>16L*MB)throw new IOException("请选择 16 MB 以内的文件");
        boolean zip;
        try(InputStream in=new FileInputStream(file)){zip=in.read()==80&&in.read()==75;}
        byte[] data;
        if(zip){
            try(ZipFile z=new ZipFile(file,password)){
                FileHeader chosen=null;boolean excel=false;
                for(FileHeader f:z.getFileHeaders()){
                    String name=f.getFileName().toLowerCase(Locale.ROOT);
                    if(name.equals("xl/workbook.xml"))excel=true;
                    if(f.isDirectory()||name.startsWith("__macosx/")||name.contains("/._"))continue;
                    if(name.endsWith(".csv")||name.endsWith(".xlsx")||name.endsWith(".json")){
                        if(chosen!=null)throw new IOException("压缩包内有多份账单，请分别选择");
                        chosen=f;
                    }
                }
                if(excel){try(InputStream in=new FileInputStream(file)){data=bytes(in,16*MB);}}
                else if(chosen!=null){
                    if(chosen.isEncrypted()&&password.length==0)throw new IOException("该账单需要输入解压码");
                    try(InputStream in=z.getInputStream(chosen)){data=bytes(in,16*MB);}
                }else throw new IOException("压缩包里未找到 CSV、XLSX 或 JSON");
            }catch(net.lingala.zip4j.exception.ZipException e){throw new IOException("无法打开压缩包，请检查解压码或先自行解压");}
        }else try(InputStream in=new FileInputStream(file)){data=bytes(in,16*MB);}
        if(data.length>2&&data[0]==80&&data[1]==75)bill.xlsx(data);
        else{
            int pos=data.length>=3&&(data[0]&255)==239&&(data[1]&255)==187&&(data[2]&255)==191?3:0;
            while(pos<data.length&&Character.isWhitespace((char)data[pos]))pos++;
            if(pos<data.length&&data[pos]=='{')bill.json(data);else bill.csv(data);
        }
        if(!bill.history&&bill.fields==null)throw new IOException("请选本地账本 JSON、CSV，或微信和支付宝原始对账表格");
        if(bill.lines.isEmpty())throw new IOException("没有可导入的流水，其他 "+bill.other+" 条，异常 "+bill.bad+" 条");
        return bill;
    }
    void csv(byte[] data)throws IOException{
        String src;
        try{src=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();}
        catch(CharacterCodingException ex){src=new String(data,Charset.forName("GB18030"));}
        if(src.startsWith("\ufeff"))src=src.substring(1);
        if(src.indexOf('\u0000')>=0)throw new IOException("文件格式不受支持");
        ArrayList<String> row=new ArrayList<>();StringBuilder field=new StringBuilder();boolean quote=false;
        for(int i=0;i<=src.length();i++){
            char c=i<src.length()?src.charAt(i):'\n';
            if(c=='"'&&(quote||field.length()==0)){
                if(quote&&i+1<src.length()&&src.charAt(i+1)=='"'){field.append('"');i++;}
                else quote=!quote;
            }else if(!quote&&(c==','||c=='\r'||c=='\n')){
                row.add(field.toString());field.setLength(0);
                if(row.size()>200)throw new IOException("CSV 列数异常");
                if(c!=','){accept(row);row.clear();if(c=='\r'&&i+1<src.length()&&src.charAt(i+1)=='\n')i++;}
            }else field.append(c);
            if(field.length()>65536)throw new IOException("CSV 字段过长");
        }
        if(quote)throw new IOException("CSV 引号未闭合");
    }
    static final List<String> KEYS=Arrays.asList("id","date","type","category","note","amount","createdAt");
    void json(byte[] data)throws IOException{
        history=true;platform=Book.HISTORY;
        boolean found=false;
        try(JsonReader r=new JsonReader(new InputStreamReader(new ByteArrayInputStream(data),StandardCharsets.UTF_8.newDecoder()))){
            r.setStrictness(Strictness.STRICT);r.setNestingLimit(24);
            r.beginObject();
            while(r.hasNext()){
                String name=r.nextName();
                if(name.equals("budgets")&&r.peek()==JsonToken.BEGIN_OBJECT){
                    r.beginObject();budgets=r.hasNext();while(r.hasNext()){r.nextName();r.skipValue();}r.endObject();continue;
                }
                if(!name.equals("entries")){r.skipValue();continue;}
                if(found)throw new IOException("文件有多组 entries，请检查备份");
                found=true;r.beginArray();
                while(r.hasNext()){
                    r.beginObject();
                    String[] values=new String[7];boolean duplicate=false;
                    while(r.hasNext()){
                        int i=KEYS.indexOf(r.nextName());
                        if(i<0){r.skipValue();continue;}
                        if(values[i]!=null)duplicate=true;
                        if(r.peek()==JsonToken.NULL){r.nextNull();values[i]="";}
                        else values[i]=r.nextString();
                    }
                    r.endObject();
                    if(duplicate){bad++;continue;}
                    local(values[0],values[1],values[2],values[3],values[4],values[5],values[6]);
                }
                r.endArray();
            }
            r.endObject();
            if(!found||r.peek()!=JsonToken.END_DOCUMENT)throw new IOException("未找到有效的本地账本 entries");
        }catch(IllegalStateException|com.google.gson.stream.MalformedJsonException ex){
            throw new IOException("JSON 结构有误，请选择完整的原始账本文件");
        }
    }
    void local(String sourceId,String day,String kind,String cat,String note,String amt,String createdAt)throws IOException{
        try{
            if(sourceId==null||!sourceId.matches("[A-Za-z0-9_.:-]{1,128}")||day==null||kind==null||
                amt==null||!amt.matches("[0-9]{1,10}(?:\\.[0-9]{1,2})?"))throw new IllegalArgumentException();
            boolean incoming=kind.equals("收入")||kind.equals("income");
            if(!incoming&&!kind.equals("支出")&&!kind.equals("expense"))throw new IllegalArgumentException();
            if(note==null)note="";if(cat==null)cat="";
            if(cat.length()>50||note.length()>240)throw new IllegalArgumentException();
            long fen=new BigDecimal(amt).movePointRight(2).longValueExact();
            long t=LocalDate.parse(day).atStartOfDay(Book.ZONE).toEpochSecond();
            long when=createdAt==null||createdAt.isEmpty()?0:createdAt.matches("\\d{13}")?Long.parseLong(createdAt):Math.multiplyExact(parseTime(createdAt),1000L);
            if(t<0||t>4102444800L||when<0||when>4102444800999L||fen<=0||fen>100000000000L)throw new IllegalArgumentException();
            String p=note.startsWith("[微信]")||note.startsWith("[微信支付]")?Book.WX:note.startsWith("[支付宝]")?Book.ALI:Book.OTHER;
            boolean refund=incoming&&("退款".equals(cat)||"退费".equals(cat));
            Book.Row v=new Book.Row(Book.hash("history|"+sourceId),p,t,fen,refund,false,"",note,cat,"历史导入","",edit);
            v.localId=sourceId;v.createdMs=when;v.income=incoming&&!refund;
            Book.Row previous=historical.get(v.id);
            if(previous!=null&&!previous.same(v))throw new IOException("同一原始 ID 对应不同流水，请检查文件后重试");
            historical.put(v.id,v);lines.add(v);
        }catch(RuntimeException ex){bad++;}
        if(lines.size()>20000)throw new IOException("单次最多 2 万条，请分批导入");
    }
    // Date-only records have no platform order number. Warn about possible overlap without merging by amount.
    static String overlapKey(Book.Row row){
        if(row.notice||row.income||Book.OTHER.equals(row.platform))return null;
        return row.group()+"|"+Book.stamp(row.time).substring(0,10);
    }
    static final class Preview {
        final int[] counts;
        final int overlaps;
        Preview(int[] counts,int overlaps){this.counts=counts;this.overlaps=overlaps;}
    }
    // Apply the real merge to a disposable copy, so warnings and totals agree.
    Preview preview(Book existing)throws IOException{
        Set<String> known=new HashSet<>();
        for(Book.Row r:existing.rows.values())if(r.local()!=history){
            String k=overlapKey(r);if(k!=null)known.add(k);
        }
        Set<String> possible=new HashSet<>();
        for(Book.Row r:lines)if(!existing.rows.containsKey(r.id)&&known.contains(overlapKey(r)))possible.add(r.id);
        int[] counts=existing.add(lines);
        possible.removeAll(existing.covered);
        return new Preview(counts,possible.size());
    }
    static final Pattern DATE=Pattern.compile("^(\\d{4})[-/年.](\\d{1,2})[-/月.](\\d{1,2})日?[ T]+(\\d{1,2}):(\\d{1,2})(?::(\\d{1,2}))?(?:\\.\\d+)?$");
    static long parseTime(String s){
        Matcher m=DATE.matcher(s);
        if(m.matches()){
            int[] v=new int[6];for(int i=0;i<6;i++)if(m.group(i+1)!=null)v[i]=Integer.parseInt(m.group(i+1));
            return LocalDateTime.of(v[0],v[1],v[2],v[3],v[4],v[5]).atZone(Book.ZONE).toEpochSecond();
        }
        double num=Double.parseDouble(s);
        if(!(num>35000&&num<73050))throw new IllegalArgumentException();
        // Excel serials are wall-clock dates. Apply contemporary offset only after building the target date.
        return LocalDate.of(1899,12,30).atStartOfDay().plusSeconds(Math.round(num*86400)).atZone(Book.ZONE).toEpochSecond();
    }
    static String value(List<String> a,int col){
        if(col<0||col>=a.size())return "";
        return a.get(col).replace("\ufeff","").trim().replaceFirst("^[\u0060']","").trim();
    }
    int find(String... options){
        for(String opt:options)for(int k=0;k<fields.length;k++)if(fields[k].equals(opt))return k;
        return -1;
    }
    void accept(List<String> row)throws IOException{
        if(row.isEmpty())return;
        if(fields==null){
            if(row.size()<5)return;
            fields=new String[row.size()];
            for(int k=0;k<fields.length;k++)fields[k]=value(row,k).replaceAll("\\s","").replace('（','(').replace('）',')');
            if(find("id","ID")>=0&&find("日期")>=0&&find("类型")>=0&&find("金额")>=0&&find("分类")>=0&&find("备注")>=0&&find("创建时间")>=0){
                history=true;platform=Book.HISTORY;
                localId=find("id","ID");date=find("日期");dir=find("类型");category=find("分类");item=find("备注");
                amount=find("金额");created=find("创建时间");return;
            }
            date=find("交易时间","交易创建时间");dir=find("收/支","收支","收支类型");amount=find("金额(元)","金额","交易金额(元)");
            order=find("交易单号","交易订单号","交易号");party=find("交易对方","对方名称");
            status=find("当前状态","交易状态","状态");item=find("商品","商品说明","商品名称");category=find("交易分类","交易类型");
            if(date<0||dir<0||amount<0||party<0||status<0){fields=null;return;}
            if(find("当前状态","交易单号")>=0&&find("交易分类","交易订单号")<0)platform=Book.WX;
            else if(find("交易分类","交易订单号","收/付款方式","对方账号","交易号")>=0)platform=Book.ALI;
            else throw new IOException("无法区分平台，请选择原始个人账单");
            return;
        }
        if(history){
            if(row.size()==1&&row.get(0).trim().isEmpty())return;
            if(row.size()!=fields.length){bad++;return;}
            local(value(row,localId),value(row,date),value(row,dir),row.get(category),row.get(item),value(row,amount),value(row,created));return;
        }
        String at=value(row,date),direction=value(row,dir),amt=value(row,amount);
        if(at.isEmpty()||at.equals("交易时间")||at.startsWith("-")||at.startsWith("共"))return;
        String st=value(row,status),cat=value(row,category),desc=value(row,item),who=value(row,party);
        if(st.matches(".*(关闭|失败|已撤销|等待付款|待付款|已取消|未支付|退款中|处理中).*")){closed++;return;}
        boolean outgoing=direction.equals("支出");
        boolean refund=!outgoing&&(cat.contains("退款")||cat.contains("退费")||desc.startsWith("退款")||
            desc.startsWith("退费")||st.contains("退款成功")||st.contains("退款到账")||direction.equals("退款"));
        if(!refund&&!outgoing){other++;return;}
        try{
            long t=parseTime(at);
            long f=new BigDecimal(amt.replaceAll("[￥¥元,\\s]","")).abs().movePointRight(2).longValueExact();
            if(f<=0||f>100000000000L||t<0||t>4102444800L)throw new IllegalArgumentException();
            String no=value(row,order);
            if(no.equals("/")||no.equals("-")||no.toUpperCase(Locale.ROOT).contains("E+"))no="";
            String base=platform+"|"+refund+"|";
            String token=no.isEmpty()?"fallback|"+t+"|"+f+"|"+who+"|"+desc+"|"+cat:"id|"+no;
            if(no.isEmpty())token+="|n="+occurrences.merge(Book.hash(base+token),1,Integer::sum);
            String id=Book.hash(base+token);
            lines.add(new Book.Row(id,platform,t,f,refund,false,who,desc,cat,st,no,edit));
        }catch(RuntimeException ex){bad++;}
        if(lines.size()>20000)throw new IOException("单次最多 2 万条，请分批导入");
    }

    // Only read text cells and cached values. Never execute workbook formulas or extract paths.
    void xlsx(byte[] data)throws Exception{
        byte[] strings=null,sheet=null;int count=0,total=0;
        try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(data))){
            ZipEntry e;
            while((e=zip.getNextEntry())!=null){
                if(++count>200)throw new IOException("工作簿内容过多");
                String name=e.getName();
                byte[] content=bytes(zip,24*MB-total);total+=content.length;
                if(name.equals("xl/sharedStrings.xml"))strings=content;
                if(name.equals("xl/worksheets/sheet1.xml"))sheet=content;
            }
        }
        if(sheet==null)throw new IOException("工作簿缺少第一张工作表");
        final ArrayList<String> dict=new ArrayList<>();
        if(strings!=null)parse(strings,new DefaultHandler(){
            StringBuilder s;boolean text;
            public void startElement(String uri,String n,String q,Attributes a){
                if(n.equals("si"))s=new StringBuilder();if(n.equals("t"))text=true;
            }
            public void characters(char[] c,int i,int j){if(text&&s!=null)s.append(c,i,j);}
            public void endElement(String uri,String n,String q)throws SAXException{
                if(n.equals("t"))text=false;
                if(n.equals("si")){if(dict.size()>=250000)throw new SAXException();dict.add(s.toString());}
            }
        });
        parse(sheet,new DefaultHandler(){
            List<String> row=new ArrayList<>();
            String type;boolean inside;int index;StringBuilder v=new StringBuilder();
            public void startElement(String uri,String n,String q,Attributes a)throws SAXException{
                if(n.equals("row"))row.clear();
                if(n.equals("c")){
                    v.setLength(0);type=a.getValue("t");String address=a.getValue("r");int p=0;
                    if(address!=null)for(char c:address.toCharArray()){
                        if(c<'A'||c>'Z')break;
                        p=p*26+(c-'A'+1);if(p>200)throw new SAXException();
                    }
                    index=p==0?row.size():p-1;
                    if(index>=200)throw new SAXException();
                }
                if(n.equals("t")||n.equals("v"))inside=true;
            }
            public void characters(char[] c,int i,int j){if(inside)v.append(c,i,j);}
            public void endElement(String uri,String n,String q)throws SAXException{
                if(n.equals("t")||n.equals("v"))inside=false;
                if(n.equals("c")){
                    while(row.size()<=index)row.add("");
                    String cell=v.toString();
                    if("s".equals(type)&&!cell.isEmpty())cell=dict.get(Integer.parseInt(cell));
                    row.set(index,cell);
                }
                if(n.equals("row"))try{accept(row);}catch(IOException ex){throw new SAXException(ex);}
            }
        });
    }
    static void parse(byte[] xml,DefaultHandler h)throws Exception{
        String text=new String(xml,StandardCharsets.UTF_8);
        if(text.indexOf('\0')>=0||text.contains("<!DOCTYPE")||text.contains("<!ENTITY"))throw new IOException("拒绝包含外部实体的文件");
        SAXParserFactory f=SAXParserFactory.newInstance();f.setNamespaceAware(true);f.setValidating(false);
        f.newSAXParser().parse(new InputSource(new StringReader(text)),h);
    }
}
