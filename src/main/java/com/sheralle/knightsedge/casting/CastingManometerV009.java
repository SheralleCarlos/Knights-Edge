package com.sheralle.knightsedge.casting;

import java.util.List;

/** Display-only hydrostatics in model units; one block is one metre and sixteen units. */
public final class CastingManometerV009 {
    public static final double REFERENCE_KPA=101.325, DENSITY=1000, GRAVITY=9.81;
    public record Section(double bottom,double top,double area) {
        public Section {
            finite(bottom);finite(top);finite(area);
            if(bottom>=top || area<=0 || area>4096)throw new IllegalArgumentException("Measurement section");
        }
    }
    public record Branch(List<Section> sections,double minimum,double maximum) {
        public Branch {
            sections=List.copyOf(sections);finite(minimum);finite(maximum);
            if(sections.isEmpty() || sections.size()>128 || minimum>=maximum)
                throw new IllegalArgumentException("Measurement branch");
            // Every allowed surface must lie in a genuine connected vertical passage.
            java.util.TreeSet<Double> cuts=new java.util.TreeSet<>(List.of(minimum,maximum));
            for(Section s:sections){if(s.bottom()>minimum && s.bottom()<maximum)cuts.add(s.bottom());if(s.top()>minimum && s.top()<maximum)cuts.add(s.top());}
            Double prior=null;
            for(double cut:cuts){if(prior!=null){double y=(prior+cut)/2,area=0;for(Section s:sections)if(y>s.bottom() && y<s.top())area+=s.area();if(area<=0)throw new IllegalArgumentException("Disconnected measurement branch");}prior=cut;}
        }
        public double volume(double y) {
            finite(y);double sum=0;
            for(Section s:sections)sum+=s.area()*Math.max(0,Math.min(s.top(),y)-s.bottom());
            return sum;
        }
        double inverse(double volume) {
            double y=minimum;
            if(volume<=volume(y))return y;
            for(int i=0;i<=sections.size()*2;i++){
                double next=next(y,maximum),a=volume(y),b=volume(next);
                if(volume<=b || next==maximum)return b==a?y:Math.max(y,Math.min(next,y+(volume-a)*(next-y)/(b-a)));
                y=next;
            }
            throw new IllegalStateException("Measurement section inverse budget");
        }
        double next(double y,double end){
            double next=end;for(Section s:sections){if(s.bottom()>y)next=Math.min(next,s.bottom());if(s.top()>y)next=Math.min(next,s.top());}return next;
        }
    }
    public record Geometry(Branch well,Branch reference,double pipeVolume,double fixedVolume) {
        public Geometry {
            finite(pipeVolume);finite(fixedVolume);
            if(pipeVolume<=0 || fixedVolume<=pipeVolume || fixedVolume>200000)
                throw new IllegalArgumentException("Independent measurement charge");
            double low=Math.max(well.minimum(),reference.minimum()),high=Math.min(well.maximum(),reference.maximum());
            double liquid=fixedVolume-pipeVolume;
            if(low>=high || liquid<well.volume(low)+reference.volume(low) || liquid>well.volume(high)+reference.volume(high))
                throw new IllegalArgumentException("No conserved ambient common surface");
        }
    }
    public enum Range { BELOW, IN_RANGE, ABOVE, CHARGE_INCOMPATIBLE }
    public record Reading(double wellY,double referenceY,double requestedHead,double actualHead,
                          double minimumKPa,double maximumKPa,double conservedVolume,Range range) {}
    public static Reading solve(Geometry g,double absoluteKPa,double volume) {
        return solve(g,absoluteKPa,REFERENCE_KPA,volume);
    }
    public static Reading solve(Geometry g,double absoluteKPa,double referenceKPa,double volume) {
        finite(absoluteKPa);finite(referenceKPa);finite(volume);
        if(absoluteKPa<0 || absoluteKPa>1e12 || referenceKPa<0 || referenceKPa>1e12 || volume<=0 || volume>200000)
            throw new IllegalArgumentException("Measurement pressure/charge");
        double liquid=volume-g.pipeVolume();
        double minimumVolume=g.well().volume(g.well().minimum())+g.reference().volume(g.reference().minimum());
        double maximumVolume=g.well().volume(g.well().maximum())+g.reference().volume(g.reference().maximum());
        double requested=(absoluteKPa-referenceKPa)*1000/(DENSITY*GRAVITY)*16;
        if(liquid<minimumVolume || liquid>maximumVolume)
            return new Reading(Double.NaN,Double.NaN,requested,Double.NaN,Double.NaN,Double.NaN,volume,Range.CHARGE_INCOMPATIBLE);
        double lo=g.well().inverse(Math.max(g.well().volume(g.well().minimum()),liquid-g.reference().volume(g.reference().maximum())));
        double hi=g.well().inverse(Math.min(g.well().volume(g.well().maximum()),liquid-g.reference().volume(g.reference().minimum())));
        double maxHead=g.reference().inverse(liquid-g.well().volume(lo))-lo;
        double minHead=g.reference().inverse(liquid-g.well().volume(hi))-hi;
        double head=Math.max(minHead,Math.min(maxHead,requested));
        Range range=requested<minHead?Range.BELOW:requested>maxHead?Range.ABOVE:Range.IN_RANGE;
        lo=Math.max(g.well().minimum(),g.reference().minimum()-head);
        hi=Math.min(g.well().maximum(),g.reference().maximum()-head);
        double well=jointLevel(g,head,liquid,lo,hi),reference=well+head;
        return new Reading(well,reference,requested,reference-well,
            referenceKPa+minHead/16*DENSITY*GRAVITY/1000,
            referenceKPa+maxHead/16*DENSITY*GRAVITY/1000,
            g.well().volume(well)+g.reference().volume(reference)+g.pipeVolume(),range);
    }
    private static double jointLevel(Geometry g,double head,double liquid,double lo,double hi){
        if(lo>=hi)return lo;
        for(int i=0;i<=2*(g.well().sections().size()+g.reference().sections().size());i++){
            double next=g.well().next(lo,hi);
            // Compare shifted cuts in well coordinates: (lo+head)-head can revisit the same cut.
            for(Section s:g.reference().sections()){
                double bottom=s.bottom()-head,top=s.top()-head;
                if(bottom>lo)next=Math.min(next,bottom);
                if(top>lo)next=Math.min(next,top);
            }
            double a=g.well().volume(lo)+g.reference().volume(lo+head),b=g.well().volume(next)+g.reference().volume(next+head);
            if(liquid<=b || next>=hi)return b==a?lo:Math.max(lo,Math.min(next,lo+(liquid-a)*(next-lo)/(b-a)));
            if(next<=lo)throw new IllegalStateException("Measurement section progress");lo=next;
        }
        throw new IllegalStateException("Measurement joint section budget");
    }
    private static void finite(double n){if(!Double.isFinite(n))throw new IllegalArgumentException("Nonfinite measurement geometry");}
    private CastingManometerV009(){}
}
