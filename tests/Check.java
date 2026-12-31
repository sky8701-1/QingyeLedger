package io.leaf.bills;

import java.io.*;
import java.time.YearMonth;
import java.util.*;
import java.nio.file.*;
import java.nio.charset.*;
import java.util.zip.*;
import java.net.*;
import java.security.*;
import javax.net.ssl.*;
import com.sun.net.httpserver.*;
import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.enums.EncryptionMethod;

public class Check {
    static int tests;
    static void ok(boolean b,String name){
        if(!b)throw new AssertionError(name);
        System.out.println("OK "+(++tests)+" "+name);
    }
    interface Test {void run()throws Exception;}
    static void failure(Test t,String name)throws Exception{
        try{t.run();}catch(Exception ex){ok(true,name);return;}throw new AssertionError(name);
    }
    static void entry(ZipOutputStream z,String name,String value)throws Exception{
        z.putNextEntry(new ZipEntry(name));z.write(value.getBytes("UTF-8"));z.closeEntry();
    }
    static File zip(Path dir,File input,EncryptionMethod method)throws Exception{
        File dst=dir.resolve(input.getName()+".zip").toFile();
        ZipParameters p=new ZipParameters();p.setEncryptFiles(true);p.setEncryptionMethod(method);
        try(ZipFile z=new ZipFile(dst,"001234".toCharArray())){z.addFile(input,p);}
        return dst;
    }
    static File xlsx(Path dir)throws Exception{
        File file=dir.resolve("wx.xlsx").toFile();
        String[] names={"交易时间","交易类型","交易对方","商品","收/支","金额(元)","支付方式","当前状态","交易单号","商户单号","备注"};
        String[] values={"2026/11/30 23:59:22","商户消费","星河超市","饮料","支出","¥12.50","零钱","支付成功","420000000000000123456789","","/"};
        String start="<?xml version=\"1.0\" encoding=\"UTF-8\"?>";
        StringBuilder table=new StringBuilder(start+"<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData><row r=\"16\">"),
            dic=new StringBuilder(start+"<sst>");
        for(int i=0;i<names.length;i++){
            dic.append("<si><t>"+names[i]+"</t></si>");
            table.append("<c r=\""+(char)('A'+i)+"16\" t=\"s\"><v>"+i+"</v></c>");
        }
        table.append("</row><row r=\"17\">");
        for(int i=0;i<values.length;i++)table.append("<c r=\""+(char)('A'+i)+"17\" t=\"inlineStr\"><is><t>"+values[i]+"</t></is></c>");
        table.append("</row><row r=\"18\"><c r=\"A18\"><v>46357.50</v></c><c r=\"B18\" t=\"inlineStr\"><is><t>商户消费退款</t></is></c><c r=\"E18\"><v>其他</v></c><c r=\"F18\"><v>2.5</v></c><c r=\"H18\"><v>退款成功</v></c><c r=\"I18\"><v>RF2</v></c></row></sheetData></worksheet>");
        try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(file))){
            entry(z,"xl/workbook.xml","<workbook/>");entry(z,"xl/sharedStrings.xml",dic+"</sst>");entry(z,"xl/worksheets/sheet1.xml",table.toString());
        }
        return file;
    }
    static String secret="only-a-test-key-789";
    public static void main(String[] args)throws Exception{
        Path dir=Paths.get(args[0]);
        String header="支付宝交易记录明细查询\r\n说明行\r\n交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注,\r\n";
        String item="2026-12-01 13:22:14,餐饮美食,\"甲,乙店\",/,\"咖啡\n加冰\",支出,12.50,余额,交易成功,20261201123456789999\t,123,,\r\n";
        String csv=header+item+item.replace("89999","81111")+
            "2026-12-01 13:30:00,退款,店,/,退款-咖啡,不计收支,2.50,余额,退款成功,rf12,123,,\n"+
            "2026-11-02 10:00:00,服饰,店,/,T恤,支出,100,余额,交易关闭,id2,123,,\n"+
            "2026-12-03 08:00:00,转账,小王,/,转账,收入,10,余额,交易成功,id3,123,,\n"+
            "2026-12-03 19:00:00,餐饮,小王,/,晚餐,支出,xx,余额,交易成功,id4,123,,\n";
        File a=dir.resolve("ali.csv").toFile();Files.write(a.toPath(),csv.getBytes("GB18030"));
        Bills ali=Bills.read(a,new char[0]);
        testHistory(dir,ali);
        ok(ali.lines.size()==3&&ali.bad==1&&ali.other==1&&ali.closed==1,"GB18030 header, exclusions and bad row");
        ok(ali.lines.get(0).party.equals("甲,乙店")&&ali.lines.get(0).detail.contains("加冰"),"CSV quoting and embedded newline");
        ok(ali.lines.get(2).refund&&ali.lines.get(2).fen==250,"neutral refund");
        File za=zip(dir,a,EncryptionMethod.AES);
        ok(Bills.read(za,"001234".toCharArray()).lines.size()==3,"AES encrypted ZIP with leading zeros");
        failure(()->Bills.read(za,"123450".toCharArray()),"wrong ZIP password");
        File wx=xlsx(dir);
        Bills we=Bills.read(wx,new char[0]);
        testConfirmedNotice(we);
        testConfirmedAlipay(ali);
        ok(we.lines.size()==2&&we.platform.equals(Book.WX)&&we.lines.get(1).refund&&we.lines.get(0).fen==1250,"WeChat XLSX shared, inline, sparse and date cells");
        ok(Book.stamp(we.lines.get(1).time).endsWith("12:00:00"),"Excel serial date");
        ok(Bills.read(zip(dir,wx,EncryptionMethod.ZIP_STANDARD),"001234".toCharArray()).lines.size()==2,"standard ZIP around XLSX");
        failure(()->Bills.parse("<!DOCTYPE doc><doc/>".getBytes("UTF-8"),null),"DTD refused");
        Bills utf=new Bills();utf.csv(("\ufeff"+header+item).getBytes("UTF-8"));
        ok(utf.lines.get(0).order.endsWith("89999"),"UTF-8 BOM and order as text");
        Bills blanks=new Bills();blanks.csv((header+item+item).replace("20261201123456789999","").getBytes("UTF-8"));
        Book many=new Book();many.add(blanks.lines);
        ok(many.rows.size()==2&&many.add(blanks.lines)[2]==2,"separate identical purchases without order numbers");
        Bills legacy=new Bills();
        legacy.csv(("微信支付账单明细列表\\n交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注\\n"+
            "2026-11-05 11:08:11,商户消费,山茶,茶,支出,¥4.50,零钱,支付成功,10000000000000001,101,/\\n").replace("\\n","\n").getBytes("UTF-8"));
        ok(legacy.lines.size()==1&&legacy.lines.get(0).platform.equals(Book.WX),"legacy WeChat CSV");
        Book b=new Book();b.add(we.lines);b.add(ali.lines);
        ok(b.rows.size()==5&&b.add(ali.lines)[2]==3,"idempotent import with equal-amount orders");
        Bills changed=new Bills();changed.csv((header+item.replace("交易成功","已全额退款")).getBytes("UTF-8"));
        ok(b.add(changed.lines)[1]==1&&b.rows.size()==5,"order status updated without duplicate");
        long t=Bills.parseTime("2026-12-01 00:00:30")*1000;
        Book.Row wxn=Book.notification(Book.WECHAT,"微信支付","微信支付凭证 付款成功 ￥12.50，商户：星河超市","x",t);
        ok(wxn!=null&&wxn.party.equals("星河超市"),"recognize WeChat payment");
        ok(Book.notification(Book.WECHAT,"微信支付","支付凭证 支付金额：￥12.00","x",t).fen==1200,"payment voucher");
        ok(Book.notification(Book.WECHAT,"朋友","付款成功 10元","x",t)==null,"ignore WeChat chat");
        ok(Book.notification("other","微信支付","支付成功 10元","x",t)==null,"filter package");
        ok(Book.notification(Book.ALIPAY,"支付宝","支出 28.99 元，优惠 3.00 元","x",t)==null,"ignore ambiguous amounts");
        ok(Book.notification(Book.ALIPAY,"支付宝","已付款 20 元，验证码 0123","x",t)==null,"ignore one-time codes");
        ok(Book.notification(Book.ALIPAY,"支付宝","收款成功 12元","x",t)==null,"ignore income");
        ok(Book.notification(Book.ALIPAY,"支付宝","退款到账 12.50元","x",t).refund,"recognize refunds");
        ok(Book.notification(Book.ALIPAY,"支付宝","你已成功付款 1,234.56 元","x",t).fen==123456,"recognize Alipay amount");
        b.add(Arrays.asList(wxn,wxn));
        ok(b.rows.size()==6&&b.visible().size()==5,"same-event dedup and cross-month matching");
        Book.Row n=Book.notification(Book.WECHAT,"微信支付","支付成功 12.50元","y",t+10000);
        b.add(Collections.singleton(n));
        ok(b.visible().size()==6,"one official record covers at most one notification");
        n.hidden=true;n.edit+=500;
        ok(b.visible().size()==5,"ignore unresolved notice");
        byte[] raw=b.encode();Book round=Book.decode(raw);
        ok(Arrays.equals(round.encode(),raw),"binary round trip");
        ByteArrayOutputStream out=new ByteArrayOutputStream();b.export(out);
        ok(out.toString("UTF-8").contains("星河超市")&&Book.csvCell("=1").equals("\"'=1\""),"CSV output + formula protection");
        failure(()->new Dav.Settings("http://example.org/","name","pass",secret,false),"refuse HTTP");
        failure(()->new Dav.Settings("https://name@example.org/","name","pass",secret,false),"refuse credentials in URL");
        ok(new Dav.Settings(Dav.NUTSTORE,"user","pass",secret,false).nutstore(),"Nutstore preset");
        ok(!new Dav.Settings("https://dav.jianguoyun.com.example.org/dav/","user","pass",secret,false).nutstore(),"do not apply Nutstore settings to lookalike host");
        ok(Dav.version("\"r-6b789\"",true).equals("r-6b789")&&Dav.version("r-6b789",true).equals("r-6b789"),"Nutstore If-Match normalization");
        failure(()->Dav.version("r-6b789",false),"bare version rejected on generic servers");
        failure(()->Dav.version("W/\"a\"",true),"weak validator refused on Nutstore");
        failure(()->Dav.version("*",true),"wildcard refused on Nutstore");
        failure(()->Dav.version("1,2",true),"multiple validators refused on Nutstore");
        failure(()->Dav.version("x\nz",true),"multiline version refused");
        testPages();
        SpaceAddressCheck.run();
        StatsCheck.run();
        CategoryCheck.run();
        AiClientCheck.run("offline".equals(args[1]));
        AiPromptCheck.run();
        UpdateReleaseCheck.run();
        UpdateDownloadCheck.run();
        testCategoryMemory();
        TraceCheck.run();
        RuleCheck.run();
        CaptureCheck.run();
        SampleCheck.run();
        ReplayCheck.run();
        if("offline".equals(args[1]))DirectCheck.run(null,null);
        else transport(args[1],b,ali);
        System.out.println("TOTAL PASS "+tests);
    }

    static void testConfirmedNotice(Bills we)throws Exception{
        long time=Bills.parseTime("2026-11-30 23:59:55")*1000+123;
        Book.Row notice=Book.notification(Book.WECHAT,"微信支付","支付成功 12.50元，商户：星河超市","sample",time);
        Book b=new Book();
        b.add(Collections.singleton(notice));
        b=Book.decode(b.encode());
        Book.Row confirmed=b.confirmation(notice,"日用");
        ok(confirmed.local()&&confirmed.createdMs==time&&confirmed.detail.equals("[微信] 星河超市")&&
            confirmed.direction().equals("支出")&&confirmed.fen==1250,"confirm legacy notice with original precision and merchant");
        b.add(Collections.singleton(confirmed));
        ok(b.visible().size()==1&&!b.visible().get(0).notice,"confirmed WeChat payment replaces its pending notice");
        Book saved=Book.decode(b.encode());
        failure(()->saved.confirmation(notice,"日用"),"repeated confirmation refused after restart");
        saved.add(Collections.singleton(notice));
        Direct.Plan sent=Direct.plan(saved,DirectCheck.data(),new Direct.State("test"),null);
        ok(sent.outgoing==1&&sent.notices==0,"only confirmed row enters JSON");
        Book after=Book.decode(sent.encoded);
        ok(we.preview(Book.decode(sent.encoded)).overlaps==0,"preview excludes confirmed payment from date-only overlap warnings");
        int[] added=after.add(we.lines);
        ok(added[0]==1&&added[3]==1,"matched order excluded from new imports while refund remains separate");
        Stats totals=Stats.calculate(after.visible(),YearMonth.of(2026,11),false,r->r.category);
        ok(totals.expense==1250,"official import does not charge the confirmed WeChat payment again");
        Book again=Book.decode(after.encode());
        ok(again.add(we.lines)[2]==2&&again.visible().size()==2,"reopening and reimporting orders is idempotent");
        Direct.Plan next=Direct.plan(again,sent.output,sent.next,null);
        ok(next.issues.isEmpty()&&next.outgoing==1&&new Direct.Document(next.output).items.size()==2&&
            new Direct.Document(next.output).items.containsKey(confirmed.localId),"confirmed payment keeps sync ID when order arrives");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        again.export(out);
        String csv=out.toString("UTF-8");
        ok(csv.split("\r\n").length==3&&csv.contains("420000000000000123456789")&&csv.contains("日用")&&
            csv.contains("2026-11-30 23:59:55,"),"export shows official order once with confirmed category and time");
        Bills edit=new Bills();
        edit.local(confirmed.localId,"2026-11-30","支出","食品","买菜","12.50",Long.toString(time));
        Book edited=Book.decode(sent.encoded);
        edited.add(edit.lines);
        edited.add(we.lines);
        Direct.Plan update=Direct.plan(edited,sent.output,sent.next,null);
        Book.Row synced=new Direct.Document(update.output).rows.get(confirmed.localId);
        ok(update.issues.isEmpty()&&update.book.visible().size()==2&&synced.detail.equals("买菜")&&
            synced.category.equals("食品")&&synced.createdMs==time,"manual memo and category survive later statement and sync");
        Bills moved=new Bills();
        moved.local(confirmed.localId,"2026-11-29","支出","食品","买菜","12.50",Long.toString(time));
        Book differentDay=Book.decode(sent.encoded);
        differentDay.add(moved.lines);
        differentDay.add(we.lines);
        ok(differentDay.visible().size()==3,"a manually changed posting date cannot silently consume an unrelated order");
        Bills differentPlatform=new Bills();
        differentPlatform.local(confirmed.localId,"2026-11-30","支出","食品","[支付宝] 买菜","12.50",Long.toString(time));
        Book corrected=Book.decode(sent.encoded);
        corrected.add(differentPlatform.lines);
        corrected.add(we.lines);
        ok(corrected.visible().size()==3,"explicit platform correction prevents a cross-platform merge");
    }

    static void testConfirmedAlipay(Bills ali)throws Exception{
        long time=Bills.parseTime("2026-12-01 13:22:14")*1000;
        Book.Row one=Book.notification(Book.ALIPAY,"支付宝","已付款 12.50元","a",time+180000);
        Book.Row two=Book.notification(Book.ALIPAY,"支付宝","已付款 12.50元","b",time+20000);
        Book.Row refund=Book.notification(Book.ALIPAY,"支付宝","退款到账 2.50元","rf",time+468000);
        Book b=new Book();
        b.add(Arrays.asList(one,two,refund));
        Book.Row first=b.confirmation(one,"其他"),back=b.confirmation(refund,"餐饮");
        b.add(Arrays.asList(first,back));
        ok(b.title(first).equals("支付宝付款"),"merchant-free confirmation remains recognizable");
        Stats before=Stats.calculate(b.visible(),YearMonth.of(2026,12),false,r->r.category);
        ok(before.expense==1250&&before.refund==250&&before.income==0&&back.category.equals("退款"),
            "Alipay confirmation counts payments and refunds immediately");
        b.add(Arrays.asList(ali.lines.get(0),ali.lines.get(2)));
        ok(b.title(first).equals("甲,乙店"),"missing merchant filled from the linked official order");
        ok(b.visible().size()==3&&b.visible().contains(two)&&b.matchedOrders.size()==2,
            "inclusive three minutes, each order consumed once, remaining notice still pending");
        b.add(Collections.singleton(b.confirmation(two,"餐饮")));
        ok(b.visible().size()==3&&b.matchedOrders.size()==2,"same amount payments remain distinct with one order");
        b.add(ali.lines);
        ok(b.visible().size()==3&&b.matchedOrders.size()==3,"two simultaneous orders cover two confirmed payments");
        Book wrong=new Book();
        Book.Row late=Book.notification(Book.ALIPAY,"支付宝","已付款 12.50元","late",time+181000);
        Book.Row wx=Book.notification(Book.WECHAT,"微信支付","已付款 12.50元","wx",time);
        Book.Row reverse=Book.notification(Book.ALIPAY,"支付宝","退款到账 12.50元","r",time);
        Book.Row diff=Book.notification(Book.ALIPAY,"支付宝","已付款 12.51元","diff",time);
        for(Book.Row n:Arrays.asList(late,wx,reverse,diff)){
            wrong.add(Collections.singleton(n));
            wrong.add(Collections.singleton(wrong.confirmation(n,"其他")));
        }
        wrong.add(Collections.singleton(ali.lines.get(0)));
        ok(wrong.visible().size()==5&&wrong.matchedOrders.isEmpty(),"late or different platform, direction or fen never merged");
        Book stale=new Book();
        stale.add(Arrays.asList(one,ali.lines.get(0)));
        failure(()->stale.confirmation(one,"其他"),"official import wins the race with a stale confirmation screen");
        two.hidden=true;
        stale.add(Collections.singleton(two));
        failure(()->stale.confirmation(two,"其他"),"ignored notice cannot be confirmed");
        Book close=new Book();
        for(long offset:new long[]{0,180}){
            Book.Row n=Book.notification(Book.ALIPAY,"支付宝","已付款 12.50元","close",time+offset*1000);
            close.add(Collections.singleton(n));
            close.add(Collections.singleton(close.confirmation(n,"其他")));
        }
        Bills pair=new Bills();
        pair.csv(("交易时间,交易分类,交易对方,收/支,金额,交易状态,交易订单号\n"+
            "2026-12-01 13:24:44,消费,店,支出,12.50,交易成功,first\n"+
            "2026-12-01 13:28:04,消费,店,支出,12.50,交易成功,second\n").getBytes("UTF-8"));
        close.add(pair.lines);
        ok(close.visible().size()==2,"overlapping time windows match two distinct orders one to one");
    }

    static void testPages(){
        List<Page> tabs=new ArrayList<>();
        for(Page page:Page.values())if(page.parent==null)tabs.add(page);
        ok(tabs.equals(Arrays.asList(Page.HOME,Page.STATS,Page.SPACE,Page.SETTINGS))&&!Page.SPACE.needsLedger(),
            "space is an independent tab between statistics and settings, even if the ledger cannot load");
        ok(Page.AI.parent==Page.CATEGORIES&&Page.AI.tab()==Page.SETTINGS&&Page.AI.needsLedger(),
            "AI connections are nested under categories and keep the settings tab");
        for(Page page:Arrays.asList(Page.CAPTURE,Page.CLOUD,Page.CATEGORIES,Page.WORDS,Page.BANKS,Page.DIAGNOSTICS)){
            ok(page.tab()==Page.SETTINGS&&page.parent==Page.SETTINGS,
                page+" highlights and returns to settings");
        }
        ok(!Page.SETTINGS.needsLedger()&&!Page.CAPTURE.needsLedger()&&!Page.WORDS.needsLedger()
            &&!Page.BANKS.needsLedger()&&!Page.DIAGNOSTICS.needsLedger(),
            "notification settings stay available after ledger read errors");
        ok(Page.HOME.needsLedger()&&Page.STATS.needsLedger()&&Page.CLOUD.needsLedger()&&Page.CATEGORIES.needsLedger(),
            "ledger, statistics, categories and WebDAV require a successful load");
    }

    static void testCategoryMemory()throws Exception{
        Map<String,String> rules=CategoryMemory.decode(null);
        String key=Categories.key("","[微信] 云间咖啡",false);
        rules.put(key,"同事聚餐");
        byte[] raw=CategoryMemory.encode(rules);
        Map<String,String> restored=CategoryMemory.decode(raw);
        Categories classifier=new Categories(restored);
        ok(classifier.suggest("云间咖啡","",false).equals("同事聚餐"),"learned categories survive reloading");
        ok(!classifier.suggest("云间咖啡","",true).equals("同事聚餐"),"learned direction isolated");
        failure(()->CategoryMemory.decode(Arrays.copyOf(raw,raw.length-1)),"truncated category data rejected");
        failure(()->CategoryMemory.decode(Arrays.copyOf(raw,raw.length+1)),"extra category data rejected");
        failure(()->CategoryMemory.encode(Collections.singletonMap(key,"退款")),"remembering a refund as a category rejected");
        List<Book.Row> demo=StatsDemo.rows(YearMonth.of(2024,2));
        Stats example=Stats.calculate(demo,YearMonth.of(2024,2),false,new Categories(Collections.emptyMap())::resolve);
        ok(example.expenseGroups.size()>=5&&example.income>0&&example.refund>0&&example.previousExpense>0,
            "isolated example includes categories, income, refund and comparison");
    }

    static void testHistory(Path dir,Bills ali)throws Exception{
        String obj="{\"createdAt\":1767225600123,\"id\":\"hist-a\",\"date\":\"2026-12-01\",\"type\":\"expense\",\"category\":\"餐饮\",\"note\":\"[支付宝] 合成,测试\",\"amount\":12.50}";
        String inc="{\"id\":\"hist-b\",\"date\":\"2026-11-29\",\"type\":\"income\",\"category\":\"工资\",\"note\":\"测试\",\"amount\":25.01,\"createdAt\":1767225600000}";
        String refund=inc.replace("hist-b","hist-c").replace("工资","退款");
        String json="\ufeff{\"budgets\":{},\"entries\":["+inc+","+refund+","+obj+"]}";
        String csv="\ufeff\"id\",日期,类型,分类,备注,金额,创建时间\r\nhist-a,2026-12-01,支出,餐饮,\"[支付宝] 合成,测试\",12.5,2026-01-01 08:00:00\r\n"+
            "hist-b,2026-11-29,收入,工资,测试,25.01,2026-01-01 08:00:00\r\nhist-c,2026-11-29,收入,退款,测试,25.01,2026-01-01 08:00:00\r\n";
        File j=dir.resolve("synthetic.json").toFile(),c=dir.resolve("synthetic.csv").toFile();
        Files.write(j.toPath(),json.getBytes("UTF-8"));Files.write(c.toPath(),csv.getBytes("UTF-8"));
        Bills first=Bills.read(j,new char[0]),second=Bills.read(c,new char[0]);
        ok(first.history&&second.history&&first.lines.size()==3&&second.lines.size()==3,"history JSON + original CSV");
        ok(first.lines.get(0).income&&!first.lines.get(0).refund&&first.lines.get(1).refund&&!first.lines.get(1).income,"income, refund and expense are distinct");
        ok(first.lines.get(2).displayTime().equals("2026-12-01")&&first.lines.get(2).creationTime().equals("2026-01-01 08:00:00.123"),"account date separate from creation time");
        Book h=new Book();h.add(first.lines);
        ok(h.add(second.lines)[2]==3&&h.rows.size()==3,"deduplicate by ID across both formats");
        Book desktop=Reader.history(new File[]{c,j});
        ok(desktop.rows.size()==3&&desktop.rows.get(Book.hash("history|hist-a")).createdMs==1767225600123L,"desktop import in reverse order keeps milliseconds");
        ok(Book.decode(h.encode()).rows.get(Book.hash("history|hist-b")).income,"V2 carries income and UUID");
        Book old=new Book();old.add(ali.lines);
        ok(new DataInputStream(new ByteArrayInputStream(old.encode())).readInt()==Book.V1&&Book.decode(old.encode()).rows.size()==3,"legacy ledger remains readable");
        ok(first.preview(Book.decode(old.encode())).overlaps==1,"date-only overlap triggers warning");
        old.merge(h);
        ok(old.visible().size()==6&&Book.decode(old.encode()).visible().size()==6,"preserve official and local rows without false merges");
        Book.Row nt=Book.notification(Book.ALIPAY,"支付宝","支付成功 12.50元","testOnly",first.lines.get(2).time*1000);
        h.add(Collections.singleton(nt));
        ok(h.visible().size()==4,"date-only rows do not match midnight notifications");
        Bills broken=new Bills();broken.csv(csv.replace("12.5,","12.555,").getBytes("UTF-8"));
        ok(broken.bad==1&&broken.lines.size()==2,"reject fractional cents");
        failure(()->new Bills().json((json+"{}").getBytes("UTF-8")),"reject trailing JSON");
        failure(()->new Bills().json(json.replace("hist-c","hist-b").getBytes("UTF-8")),"reject conflicting duplicate ID");
    }
    static volatile byte[] file;
    static volatile boolean conflict=false,weak=false;
    static volatile int writes,rev,reads;
    static volatile boolean nut=false,drop=false;
    static void transport(String store,Book source,Bills b)throws Exception{
        char[] pw="LocalOnly2026".toCharArray();
        KeyStore ks=KeyStore.getInstance("PKCS12");
        try(InputStream in=new FileInputStream(store)){ks.load(in,pw);}
        KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());km.init(ks,pw);
        TrustManagerFactory tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());tm.init(ks);
        SSLContext ctx=SSLContext.getInstance("TLS");ctx.init(km.getKeyManagers(),tm.getTrustManagers(),null);
        HttpsServer s=HttpsServer.create(new InetSocketAddress("127.0.0.1",0),0);
        s.setHttpsConfigurator(new HttpsConfigurator(ctx));HttpsURLConnection.setDefaultSSLSocketFactory(ctx.getSocketFactory());
        s.createContext("/personal/"+Dav.NAME,x->{
            try{
                String method=x.getRequestMethod();
                System.out.println("loopback " + method+" rev="+rev);
                x.getResponseHeaders().set("Connection","close");
                if(!"Basic dXNlcjpwYXNz".equals(x.getRequestHeaders().getFirst("Authorization"))){x.sendResponseHeaders(401,-1);return;}
                if(method.equals("GET")){
                    reads++;
                    if(file==null){x.sendResponseHeaders(404,-1);return;}
                    x.getResponseHeaders().add("ETag",nut?"hash-"+rev:(weak?"W/":"")+"\""+rev+"\"");
                    x.sendResponseHeaders(200,file.length);x.getResponseBody().write(file);
                }else if(method.equals("PUT")){
                    byte[] body=Bills.bytes(x.getRequestBody(),Dav.LIMIT);
                    if(conflict){conflict=false;rev++;x.sendResponseHeaders(412,-1);return;}
                    boolean pre=file==null?"*".equals(x.getRequestHeaders().getFirst("If-None-Match")):
                        (nut?"hash-"+rev:"\""+rev+"\"").equals(x.getRequestHeaders().getFirst("If-Match"));
                    if(!pre){x.sendResponseHeaders(412,-1);return;}
                    if(drop){x.sendResponseHeaders(204,-1);return;}
                    file=body;writes++;rev++;x.sendResponseHeaders(201,-1);
                }else{x.sendResponseHeaders(405,-1);}
            }catch(Throwable ex){ex.printStackTrace();throw ex;}finally{x.close();}
        });
        s.start();
        try{
            AiClientCheck.https(s);
            UpdateReleaseCheck.https(s);
            String url="https://127.0.0.1:"+s.getAddress().getPort()+"/personal";
            Dav.Settings cfg=new Dav.Settings(url,"user","pass",secret,true);
            ok(Dav.Settings.decode(cfg.encode()).auto,"settings round trip");
            Dav.Http http=new Dav.Http(cfg);
            failure(()->Dav.sync(new Book(),new Dav.Http(new Dav.Settings(url,"user","bad",secret,false)),secret),"HTTPS invalid login");
            Book phone=new Book();phone.add(b.lines);
            Dav.sync(phone,http,secret);
            ok(writes==1&&!new String(file,StandardCharsets.UTF_8).contains("甲,乙店"),"HTTPS create with If-None-Match, encrypted contents");
            Book restored=Dav.sync(new Book(),http,secret);
            ok(Arrays.equals(restored.encode(),phone.encode())&&writes==1,"new device restore without rewriting");
            Book desktop=Reader.open(new Dav.Http(cfg).get().data,secret);
            Path csv=Paths.get(store).getParent().resolve("reader-output.csv");
            Reader.save(desktop,csv);
            ok(new String(Files.readAllBytes(csv),"UTF-8").contains("甲,乙店")&&writes==1,"read-only desktop CSV extraction");
            failure(()->Reader.save(desktop,csv),"desktop does not overwrite existing files");
            failure(()->Dav.sync(phone,http,"wrong-secret-000"),"wrong passphrase rejected");
            ok(writes==1,"no overwrite on wrong passphrase");
            conflict=true;
            Book other=new Book();
            for(Book.Row r:source.rows.values())if(Book.WX.equals(r.platform))other.add(Collections.singleton(r));
            Book merged=Dav.sync(other,http,secret);
            ok(merged.rows.size()==source.rows.size()&&writes==2&&rev==3,"conditional PUT, 412 retry and merge both devices");
            ok(Dav.sync(phone,http,secret).rows.size()==merged.rows.size()&&writes==2,"second device pulls union");
            Book.Row rw=merged.rows.get(b.lines.get(1).id);rw.state="变更";rw.edit+=1000;
            weak=true;failure(()->Dav.sync(merged,http,secret),"weak ETag blocked");weak=false;
            file[40]^=1;
            failure(()->Dav.sync(merged,http,secret),"tamper detected");
            ok(writes==2,"no unsafe overwrite");
            nut=true;file=null;writes=0;reads=0;
            Dav.Http sim=new Dav.Http(cfg){public boolean nutstore(){return true;}};
            Dav.sync(phone,sim,secret);
            ok(reads==3&&writes==1,"Nutstore initial double check and read-after-write");
            Book second=Dav.sync(other,sim,secret);
            ok(reads==5&&writes==2&&second.rows.size()==source.rows.size(),"Nutstore second sync with bare If-Match and readback");
            ok(Reader.open(sim.get().data,secret).rows.size()==source.rows.size(),"Nutstore desktop readback");
            ok(Dav.sync(new Book(),sim,secret).rows.size()==source.rows.size()&&writes==2,"Nutstore restore, no duplicate upload");
            drop=true;
            Book.Row newNotice=Book.notification(Book.ALIPAY,"支付宝","已付款 565.23 元","new",System.currentTimeMillis());
            second.add(Collections.singleton(newNotice));
            failure(()->Dav.sync(second,sim,secret),"server falsely reports success; readback mismatch detected");
            drop=false;conflict=true;
            ok(Dav.sync(second,sim,secret).rows.size()==source.rows.size()+1&&writes==3,"Nutstore 412 retry");
            Dav.Http race=new Dav.Http(cfg){
                int count;
                public boolean nutstore(){return true;}
                public Dav.Get get()throws IOException{return count++==0?new Dav.Get(null,null):super.get();}
            };
            ok(Dav.sync(new Book(),race,secret).rows.size()==source.rows.size()+1&&writes==3,"file appeared between creation checks; preserve it");
            DirectCheck.run(s,url);
        }finally{s.stop(0);}
    }
}
