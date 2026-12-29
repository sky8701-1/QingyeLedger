package io.leaf.bills;

import java.io.*;
import java.awt.*;
import javax.swing.*;
import java.nio.file.*;
import java.time.LocalDate;

public final class Reader {
    static Book open(byte[] data,String pass)throws Exception{
        if(data==null)throw new IOException("目录中没有 "+Dav.NAME+"，请先在手机上同步。");
        if(data.length>=4&&java.util.Arrays.equals(Dav.JSON_HEADER,java.util.Arrays.copyOf(data,4)))
            return json(Dav.Packet.json(data,pass).raw);
        return Book.decode(new Dav.Packet(data,pass).raw);
    }
    static Book json(byte[] plain)throws Exception{
        Book b=new Book();b.add(new Direct.Document(plain).rows.values());return b;
    }
    static Book readWeb(Dav.Settings settings)throws Exception{
        byte[] wire=new Dav.Http(settings).get().data;
        if(wire==null)throw new IOException("未找到 "+settings.filename()+"，请核对 WebDAV 目录、相对路径和加密选项");
        return json(settings.encrypted()?Dav.Packet.json(wire,settings.passphrase).raw:wire);
    }
    static void save(Book b,Path path)throws Exception{
        try(OutputStream out=Files.newOutputStream(path,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){
            b.export(out);
        }
    }
    static void message(String text){JOptionPane.showMessageDialog(null,text,"青叶账本  /  只读取账",JOptionPane.INFORMATION_MESSAGE);}
    static Book history(File[] files)throws Exception{
        Book b=new Book();
        for(File f:files){
            Bills input=Bills.read(f,new char[0]);
            if(!input.history||input.bad>0)throw new IOException("请选择原账本导出的 JSON 或 CSV。格式异常时不会导出部分数据。");
            for(Book.Row r:input.lines){
                Book.Row old=b.rows.get(r.id);
                if(old!=null&&!old.same(r))throw new IOException("不同文件中同一 ID 的记录有差异，请单独打开最新一份。");
            }
            b.add(input.lines);
        }
        return b;
    }
    static void run(){
        Object[] options={"本地 .enc / .bin","WebDAV 账本","旧版 .bin WebDAV","本地 JSON / CSV","退出"};
        int from=JOptionPane.showOptionDialog(null,"打开原账本或旧版加密账本，核对流水并导出 CSV。\n本工具不会修改网盘或保存登录凭据。",
            "青叶账本  /  电脑取账",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,options,options[1]);
        if(from<0||from>3)return;
        File[] legacy;
        if(from==3){
            JFileChooser choose=new JFileChooser();choose.setMultiSelectionEnabled(true);
            choose.setDialogTitle("选择原始 JSON 或 CSV，可同时选择两种格式核对");
            if(choose.showOpenDialog(null)!=JFileChooser.APPROVE_OPTION)return;
            legacy=choose.getSelectedFiles();if(legacy.length==0)return;
        }else legacy=null;
        File file;
        if(from==0){
            JFileChooser choose=new JFileChooser();choose.setDialogTitle("选择加密账本 .json.enc 或 "+Dav.NAME);
            if(choose.showOpenDialog(null)!=JFileChooser.APPROVE_OPTION)return;file=choose.getSelectedFile();
        }else file=null;
        JTextField url=new JTextField(35),pathField=new JTextField(35),user=new JTextField(35);
        JCheckBox encrypted=new JCheckBox("加密 JSON（文件名自动追加 .enc）",false);
        JPasswordField pwd=new JPasswordField(32),key=new JPasswordField(32);
        JPanel fields=new JPanel(new GridLayout(0,1,0,4));fields.setBorder(BorderFactory.createEmptyBorder(0,4,6,4));
        if(from==1||from==2){
            if(from==1){
                JComboBox<String> provider=new JComboBox<>(new String[]{"坚果云","自定义 WebDAV"});
                fields.add(provider);url.setText(Dav.NUT_ROOT);url.setEditable(false);
                provider.addActionListener(e->{
                    boolean custom=provider.getSelectedIndex()==1;
                    url.setEditable(custom);url.setText(custom?"":Dav.NUT_ROOT);user.setText("");pwd.setText("");key.setText("");
                });
            }
            fields.add(new JLabel("WebDAV 目录地址（HTTPS）"));fields.add(url);
            if(from==1){
                fields.add(new JLabel("JSON 相对路径，如 账本/流水.json"));fields.add(pathField);
                fields.add(encrypted);key.setEnabled(false);encrypted.addActionListener(e->key.setEnabled(encrypted.isSelected()));
            }
            fields.add(new JLabel("WebDAV 用户名"));fields.add(user);
            fields.add(new JLabel("WebDAV 密码或坚果云第三方应用密码"));fields.add(pwd);
        }
        fields.add(new JLabel("独立账本口令（仅加密文件）"));fields.add(key);
        if(from!=3&&JOptionPane.showConfirmDialog(null,fields,"只读打开账本",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION)return;
        String password=new String(pwd.getPassword()),secret=new String(key.getPassword());key.setText("");pwd.setText("");
        JDialog spinner=new JDialog((Frame)null,"青叶账本",true);
        spinner.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        spinner.add(new JLabel("正在读取并校验账本…",SwingConstants.CENTER));spinner.setSize(310,115);spinner.setLocationRelativeTo(null);
        String address=url.getText(),username=user.getText(),location=pathField.getText();
        boolean useEncryption=encrypted.isSelected();
        SwingWorker<Book,Void> task=new SwingWorker<Book,Void>(){
            protected Book doInBackground()throws Exception{
                if(legacy!=null)return history(legacy);
                if(from==1){
                    return readWeb(Dav.Settings.form(null,address,location,username,password,useEncryption,secret,secret,false));
                }
                if(file==null){
                    Dav.Settings cfg=new Dav.Settings(address,username,password,secret,false);
                    return open(new Dav.Http(cfg).get().data,secret);
                }
                try(InputStream in=new FileInputStream(file)){return open(Dav.readLimited(in),secret);}
            }
            protected void done(){spinner.dispose();}
        };
        task.execute();spinner.setVisible(true);
        try{
            Book b=task.get();
            if(legacy!=null||from==1){
                int income=0,refund=0;
                for(Book.Row row:b.rows.values()){if(row.income)income++;if(row.refund)refund++;}
                String summary="按原始 ID 去重后共 "+b.rows.size()+" 笔\n支出 "+(b.rows.size()-income-refund)+" 笔    收入 "+income+" 笔    退款 "+refund+" 笔\n\n电脑只做核对或导出。要另存为明文分析表吗？";
                if(JOptionPane.showConfirmDialog(null,summary,"历史账本核对",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
            }
            JFileChooser dest=new JFileChooser();dest.setSelectedFile(new File("青叶流水-"+LocalDate.now()+".csv"));
            dest.setDialogTitle("导出 "+b.visible().size()+" 条明文流水，请选择新的 CSV 文件");
            if(dest.showSaveDialog(null)!=JFileChooser.APPROVE_OPTION)return;
            Path path=dest.getSelectedFile().toPath();
            if(!path.toString().toLowerCase(java.util.Locale.ROOT).endsWith(".csv"))path=Paths.get(path+".csv");
            save(b,path);message("已导出 "+b.visible().size()+" 条流水。\n"+path+"\n\n请按来源列区分正式账单与待核对通知。");
        }catch(Exception e){
            Throwable cause=e.getCause()!=null?e.getCause():e;
            message(cause instanceof FileAlreadyExistsException?"文件已存在，请选择新文件名。":
                cause.getClass()==IOException.class?cause.getMessage():"打开或保存失败，请检查网络、文件和口令。");
        }
    }
    public static void main(String[] args){
        try{UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());}catch(Exception ignored){}
        SwingUtilities.invokeLater(Reader::run);
    }
}
