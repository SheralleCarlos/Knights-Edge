package com.sheralle.knightsedge.casting;
import com.sheralle.knightsedge.util.ActionSoundGate;
/** Shared full pull/hold/return clock; the decoded sound duration is its single authority. */
public final class CastingBellowsV009 {
 public static final int DURATION=ActionSoundGate.Action.BELLOWS.ticks();
 public static double pull(double age,double from){
  if(!Double.isFinite(age)||age<0||age>=DURATION)return 0;
  double pull=DURATION/5.0,hold=DURATION*3/5.0;
  if(age<pull)return from+(2.5-from)*smooth(age/pull);
  if(age<=hold)return 2.5;
  return 2.5*(1-smooth((age-hold)/(DURATION-hold)));
 }
 private static double smooth(double t){return t*t*t*(t*(t*6-15)+10);}
 private CastingBellowsV009(){}
}
