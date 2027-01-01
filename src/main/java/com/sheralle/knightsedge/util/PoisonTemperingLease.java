package com.sheralle.knightsedge.util;

/** Server-thread ownership fence. A reserved return is not a confirmed physical transfer. */
public final class PoisonTemperingLease {
    private boolean commitClaimed;
    private boolean commitBlocked;
    private boolean returnClaimed;
    private boolean returned;
    private boolean closed;

    public boolean claimCommit() {
        if (closed || commitBlocked || returnClaimed || returned || commitClaimed) return false;
        commitClaimed = true;
        return true;
    }
    public void cancelCommit() { commitBlocked = true; }
    public boolean claimReturn() {
        if (closed || returnClaimed || returned) return false;
        returnClaimed = true;
        return true;
    }
    public void confirmReturn() {
        if (!returnClaimed || closed || returned) throw new IllegalStateException("No reserved custody transfer");
        returned = true;
    }
    public void releaseUntransferredReturn() {
        if (closed || returned) throw new IllegalStateException("Already transferred custody");
        returnClaimed = false;
    }
    public boolean close() {
        if (closed) return false;
        closed = true;
        return true;
    }
    public boolean isReturned() { return returned; }
    public boolean isClosed() { return closed; }
}
