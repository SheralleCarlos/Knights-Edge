package com.sheralle.knightsedge.casting;

import net.minecraft.nbt.CompoundTag;

/** Physical gas ledger. Geometry and production rates are supplied by server integration. */
public final class CastingGasState {
    public static final double ATMOSPHERIC_KPA = 101.325;
    public static final double R = 8.31446261815324;
    private double moles;
    private boolean initialized;

    public record Snapshot(double moles, double kelvin, double freeVolumeM3, double absoluteKPa) {}

    public boolean initialized() { return initialized; }
    double ownedMoles() { return moles; }
    public void initialize(double degreesC, double freeVolumeM3, double absoluteKPa) {
        double t = kelvin(degreesC); volume(freeVolumeM3);
        if (!Double.isFinite(absoluteKPa) || absoluteKPa < 0 || absoluteKPa > 1e6)
            throw new IllegalArgumentException("Initial gas pressure");
        if (!initialized) { moles = absoluteKPa * 1000 * freeVolumeM3 / (R * t); initialized = true; }
    }
    /** A check-valved piston removes gas, never resets the charge or evacuates below its target. */
    public double pump(double degreesC, double freeVolumeM3, double targetKPa, double effectiveSweptM3) {
        volume(freeVolumeM3); double t = kelvin(degreesC);
        if (!Double.isFinite(targetKPa) || targetKPa < 0 || targetKPa > ATMOSPHERIC_KPA
            || !Double.isFinite(effectiveSweptM3) || effectiveSweptM3 < 0 || effectiveSweptM3 > 36)
            throw new IllegalArgumentException("Piston gas extraction");
        initialize(degreesC, freeVolumeM3, ATMOSPHERIC_KPA);
        double floor = targetKPa * 1000 * freeVolumeM3 / (R * t);
        double removed = Math.max(0, moles - floor) * -Math.expm1(-effectiveSweptM3 / freeVolumeM3);
        moles -= removed; return removed;
    }
    /** Internal gas gates conserve total moles at their actual externally imposed temperatures. */
    public void connect(CastingGasState other, double degreesC, double freeVolumeM3, double otherDegreesC, double otherFreeM3) {
        if (other == null || other == this) throw new IllegalArgumentException("Invalid gas connection");
        double t = kelvin(degreesC), ot = kelvin(otherDegreesC); volume(freeVolumeM3); volume(otherFreeM3);
        initialize(degreesC, freeVolumeM3, ATMOSPHERIC_KPA); other.initialize(otherDegreesC, otherFreeM3, ATMOSPHERIC_KPA);
        double total = moles + other.moles, fraction = (freeVolumeM3 / t) / (freeVolumeM3 / t + otherFreeM3 / ot);
        double next = total * fraction, otherNext = total - next;
        if (!Double.isFinite(next) || next < 0 || next > 1e9 || !Double.isFinite(otherNext) || otherNext < 0 || otherNext > 1e9)
            throw new IllegalArgumentException("Connected gas ledger outside bounds");
        moles = next; other.moles = otherNext;
    }

    record Connection(CastingGasState gas,double degrees,double freeM3){}
    /** Exact open-gate component at current imposed temperatures; metadata-only, bounded and atomic. */
    static void connectGroup(java.util.List<Connection> ports){
        if(ports.isEmpty() || ports.size()>8)throw new IllegalArgumentException("Bounded gas component");
        java.util.Set<CastingGasState> unique=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        double total=0,weight=0;double[] ratios=new double[ports.size()],next=new double[ports.size()];
        for(int i=0;i<ports.size();i++){
            Connection p=ports.get(i);volume(p.freeM3());double t=kelvin(p.degrees());
            if(p.gas()==null || !unique.add(p.gas()))throw new IllegalArgumentException("Duplicate gas component");
            ratios[i]=p.freeM3()/t;weight+=ratios[i];
            total+=p.gas().initialized?p.gas().moles:equilibriumMoles(t,p.freeM3());
        }
        double assigned=0;
        for(int i=0;i<ports.size();i++){
            next[i]=i+1==ports.size()?total-assigned:total*(ratios[i]/weight);assigned+=next[i];
            if(!Double.isFinite(next[i])||next[i]<0||next[i]>1e9)throw new IllegalArgumentException("Connected gas component bounds");
        }
        for(int i=0;i<ports.size();i++){ports.get(i).gas().moles=next[i];ports.get(i).gas().initialized=true;}
    }
    public Snapshot snapshot(double degreesC, double freeVolumeM3) {
        double kelvin = kelvin(degreesC); volume(freeVolumeM3);
        double n = initialized ? moles : equilibriumMoles(kelvin, freeVolumeM3);
        return new Snapshot(n, kelvin, freeVolumeM3, n * R * kelvin / freeVolumeM3 / 1000.0);
    }
    public void tick(double degreesC, double freeVolumeM3, double producedMoles, double exchangedFraction) {
        double kelvin = kelvin(degreesC); volume(freeVolumeM3);
        if (!Double.isFinite(producedMoles) || producedMoles < 0 || producedMoles > 1_000_000
            || !Double.isFinite(exchangedFraction) || exchangedFraction < 0 || exchangedFraction > 1)
            throw new IllegalArgumentException("Invalid gas source or opening exchange");
        double ambient = equilibriumMoles(kelvin, freeVolumeM3);
        double next = (initialized ? moles : ambient) + producedMoles;
        next += (ambient - next) * exchangedFraction;
        if (!Double.isFinite(next) || next < 0 || next > 1_000_000_000)
            throw new IllegalArgumentException("Gas ledger outside bounds");
        moles = next; initialized = true;
    }
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag(); tag.putInt("Version", 1);
        tag.putBoolean("Initialized", initialized); tag.putDouble("Moles", moles); return tag;
    }
    public void load(CompoundTag tag) {
        if (!tag.contains("Version", 3) || tag.getInt("Version") != 1 || !tag.contains("Initialized", 1)
            || !tag.contains("Moles", 6) || !Double.isFinite(tag.getDouble("Moles"))
            || tag.getDouble("Moles") < 0 || tag.getDouble("Moles") > 1_000_000_000)
            throw new IllegalArgumentException("Invalid gas payload");
        double next = tag.getDouble("Moles"); boolean active = tag.getBoolean("Initialized");
        if (!active && next != 0) throw new IllegalArgumentException("Uninitialized gas has entitlement");
        moles = next; initialized = active;
    }
    private static double kelvin(double degreesC) {
        if (!Double.isFinite(degreesC) || degreesC < 0 || degreesC > 1600)
            throw new IllegalArgumentException("Invalid actual furnace temperature");
        return degreesC + 273.15;
    }
    private static void volume(double value) {
        if (!Double.isFinite(value) || value <= 0 || value > 36)
            throw new IllegalArgumentException("Authoritative positive cavity volume required");
    }
    private static double equilibriumMoles(double kelvin, double volume) {
        return ATMOSPHERIC_KPA * 1000.0 * volume / (R * kelvin);
    }
}
