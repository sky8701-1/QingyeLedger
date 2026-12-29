package io.leaf.bills;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import java.math.BigDecimal;
import java.util.function.IntConsumer;

final class StatsCharts {
    private StatsCharts(){}

    static View trend(Main a,long[] values,boolean yearly,int selected,IntConsumer select){
        return new Trend(a,values,yearly,selected,select);
    }

    private static float sp(Main a,int size){
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,size,a.getResources().getDisplayMetrics());
    }

    // Keep tick values in fen until formatting, including for sub-yuan totals.
    private static String tick(double fen){
        int scale=fen>=100_000_000_000_000L?14:fen>=10_000_000_000L?10:fen>=1_000_000?6:2;
        String unit=scale==14?"万亿":scale==10?"亿":scale==6?"万":"";
        return BigDecimal.valueOf(fen).movePointLeft(scale).stripTrailingZeros().toPlainString()+unit;
    }

    private static final class Trend extends View {
        final Main a;
        final long[] values;
        final String[] dates,ticks;
        final boolean yearly;
        final double ceiling;
        final Paint text=new Paint(Paint.ANTI_ALIAS_FLAG),paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final IntConsumer select;
        final int slop;
        final float left;
        float downX,downY;
        boolean dragging;
        int selected,tapped=-1;

        Trend(Main a,long[] values,boolean yearly,int selected,IntConsumer select){
            super(a);
            this.a=a;
            this.values=values;
            this.yearly=yearly;
            this.select=select;
            this.selected=selected>=0&&selected<values.length?selected:-1;
            slop=ViewConfiguration.get(a).getScaledTouchSlop();
            text.setTextSize(Math.min(sp(a,11),a.d(15)));
            text.setColor(a.sub);
            dates=new String[values.length];
            long peak=0;
            for(int i=0;i<values.length;i++){
                dates[i]=(i+1)+(yearly?"月":"日");
                peak=Math.max(peak,values[i]);
            }
            // A 1/2/5 scale gives up to four intervals, without rounding a small bar to zero.
            double step=1,target=peak/4.0;
            while(step*10<target)step*=10;
            if(step<target)step*=step*2>=target?2:step*5>=target?5:10;
            int intervals=peak==0?4:(int)Math.ceil(peak/step);
            ceiling=step*intervals;
            ticks=new String[intervals+1];
            float width=0;
            for(int i=0;i<ticks.length;i++){
                ticks[i]=peak==0&&i>0?"":tick(step*i);
                width=Math.max(width,text.measureText(ticks[i]));
            }
            left=width+a.d(8);
            setClickable(values.length>0);
            setFocusable(values.length>0);
            describe();
        }

        private float slot(){return (getWidth()-left-a.d(2))/Math.max(1,values.length);}

        @Override protected void onDraw(Canvas c){
            float slot=slot(),right=left+slot*values.length;
            float textHeight=text.descent()-text.ascent();
            float top=textHeight*.5f+a.d(2),base=getHeight()-textHeight-a.d(10);
            if(slot<=0||top>=base||values.length==0)return;
            float height=base-top;
            text.setTextAlign(Paint.Align.RIGHT);
            paint.setStrokeWidth(Math.max(1,a.d(1)*.6f));
            for(int i=0;i<ticks.length;i++){
                float y=base-height*i/(ticks.length-1);
                paint.setColor(i==0?0xffd7e2dc:0xffebf0ec);
                c.drawLine(left,y,right,y,paint);
                c.drawText(ticks[i],left-a.d(6),y-(text.ascent()+text.descent())*.5f,text);
            }
            text.setTextAlign(Paint.Align.CENTER);
            float half=Math.min(slot*.32f,a.d(12)),radius=Math.min(half,a.d(4));
            float lastLeft=getWidth()-text.measureText(dates[dates.length-1]),lastRight=0;
            for(int i=0;i<values.length;i++){
                float x=left+(i+.5f)*slot;
                if(i==selected){
                    paint.setColor(a.mint);
                    c.drawRoundRect(x-half,top,x+half,base,radius,radius,paint);
                }
                paint.setColor(i==selected?a.green:0xff7bbaa2);
                if(values[i]>0){
                    float h=Math.max(1,(float)(height*(values[i]/ceiling)));
                    c.drawRoundRect(x-half,base-h,x+half,base,radius,radius,paint);
                }else if(i==selected)c.drawCircle(x,base,Math.min(a.d(3),half),paint);

                // Keep both end dates, thinning the interior labels for narrow displays.
                boolean last=i==values.length-1;
                if(i!=0&&!last&&(yearly?i%2!=0:(i+1)%5!=0))continue;
                float w=text.measureText(dates[i])*.5f;
                float cx=Math.min(getWidth()-w,Math.max(w,x));
                if(!last&&cx+w+a.d(5)>lastLeft)continue;
                if(cx-w>=lastRight||last){
                    c.drawText(dates[i],cx,getHeight()-text.descent(),text);
                    lastRight=cx+w+a.d(5);
                }
            }
        }

        private void describe(){
            String caption=yearly?"每月金额":"每日金额";
            if(selected>=0)caption+="，"+dates[selected]+"，"+Book.money(values[selected])+" 元";
            setContentDescription(caption+"，左右滑动查看");
        }

        private boolean choose(int i){
            if(i==selected||i<0||i>=values.length)return false;
            selected=i;
            describe();
            invalidate();
            select.accept(i);
            return true;
        }

        private int index(float x){
            return Math.max(0,Math.min(values.length-1,(int)((x-left)/slot())));
        }

        @Override public boolean onTouchEvent(MotionEvent e){
            float x=e.getX(),y=e.getY();
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    if(x<left||slot()<=0||values.length==0)return false;
                    downX=x;downY=y;dragging=false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if(!dragging){
                        float dx=Math.abs(x-downX);
                        if(dx<=slop||dx<=Math.abs(y-downY))return true;
                        getParent().requestDisallowInterceptTouchEvent(true);
                        dragging=true;
                    }
                    choose(index(x));
                    return true;
                case MotionEvent.ACTION_UP:
                    if(dragging)choose(index(x));
                    else if(Math.abs(y-downY)<=slop){tapped=index(x);performClick();}
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    dragging=false;
                    return true;
                default:return true;
            }
        }

        @Override public boolean performClick(){
            super.performClick();
            choose(tapped>=0?tapped:selected+1<values.length?selected+1:0);
            tapped=-1;
            return true;
        }

        @Override public boolean onKeyDown(int key,KeyEvent event){
            if(key==KeyEvent.KEYCODE_DPAD_RIGHT&&choose(selected+1))return true;
            if(key==KeyEvent.KEYCODE_DPAD_LEFT&&choose(selected-1))return true;
            return super.onKeyDown(key,event);
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){
            super.onInitializeAccessibilityNodeInfo(info);
            info.setScrollable(values.length>1);
            if(selected+1<values.length)info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            if(selected>0)info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        }

        @Override public boolean performAccessibilityAction(int action,Bundle args){
            if(action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)return choose(selected+1);
            if(action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)return choose(selected-1);
            return super.performAccessibilityAction(action,args);
        }
    }

    static View donut(Main a,long[] amounts,int[] colors,String label,String value){
        View ring=new View(a){
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            final Typeface medium=Typeface.create("sans-serif-medium",Typeface.NORMAL);
            @Override protected void onDraw(Canvas c){
                float cx=getWidth()*.5f,cy=getHeight()*.5f;
                float size=Math.min(cx,cy),stroke=size*.22f,r=size-stroke*.5f-a.d(1);
                if(r<=0)return;
                double total=0;
                int count=0;
                for(long amount:amounts)if(amount>0){total+=amount;count++;}
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(stroke);
                if(count==0){
                    paint.setColor(a.muted);
                    c.drawCircle(cx,cy,r,paint);
                }else{
                    double angle=-90;
                    for(int i=0;i<amounts.length;i++){
                        if(amounts[i]<=0)continue;
                        double sweep=360.0*amounts[i]/total;
                        float gap=count==1?0:(float)Math.min(1.8,sweep*.16);
                        paint.setColor(i<colors.length?colors[i]:a.muted);
                        c.drawArc(cx-r,cy-r,cx+r,cy+r,(float)angle+gap/2,(float)sweep-gap,false,paint);
                        angle+=sweep;
                    }
                }
                paint.setStyle(Paint.Style.FILL);
                paint.setTextAlign(Paint.Align.CENTER);
                float width=(r-stroke*.5f)*1.78f;
                line(c,label,cx,cy-size*.15f,width,12,a.sub,Typeface.DEFAULT);
                line(c,value,cx,cy+size*.15f,width,18,a.ink,medium);
            }

            private void line(Canvas c,String s,float x,float y,float width,int size,int color,Typeface font){
                paint.setTypeface(font);
                paint.setColor(color);
                paint.setTextSize(Math.min(sp(a,size),width*.18f));
                float measured=paint.measureText(s);
                if(measured>width)paint.setTextSize(paint.getTextSize()*width/measured);
                c.drawText(s,x,y-(paint.ascent()+paint.descent())*.5f,paint);
            }
        };
        ring.setContentDescription(label+"，"+value);
        return ring;
    }
}
