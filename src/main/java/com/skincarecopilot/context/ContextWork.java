package com.skincarecopilot.context;

import java.util.*;

/** Explicitly passed to role workers. All staged state commits in the final business SQL transaction. */
public final class ContextWork {
    private final String owner,session;private final Map<String,ContextStateStore.Candidate> staged=new LinkedHashMap<>();
    private boolean aborted,committed;
    private final Set<String> rebuilt=new HashSet<>();
    private final Map<String,Integer> reads=new HashMap<>();
    public synchronized void evidenceRead(ContextScope scope){checkScope(scope);if(reads.merge(scope.key(),1,Integer::sum)>12)throw new ContextLimitException();}
    public synchronized void markRebuilt(ContextScope scope){checkScope(scope);rebuilt.add(scope.key());}
    public synchronized boolean consumeRebuilt(ContextScope scope){checkScope(scope);return rebuilt.remove(scope.key());}
    private final java.util.concurrent.ConcurrentMap<String,Object> scopeLocks=new java.util.concurrent.ConcurrentHashMap<>();
    public <T> T within(ContextScope scope,java.util.function.Supplier<T> action){
        Object lock=scopeLocks.computeIfAbsent(scope.key(),k->new Object());
        synchronized(lock){check();return action.get();}
    }
    public ContextWork(String owner,String session){new ContextScope(owner,session,"validation","MAIN","0");this.owner=owner;this.session=session;}
    public ContextScope scope(String contextId,String role,String revision){check();return new ContextScope(owner,session,contextId,role,revision);}
    public synchronized void check(){if(aborted||committed||Thread.currentThread().isInterrupted())throw new ContextLimitException();}
    public synchronized ContextStateStore.Snapshot current(ContextScope scope,ContextStateStore store){
        checkScope(scope);var value=staged.get(scope.key());return value==null?store.load(scope):value.value();
    }
    public synchronized void stage(ContextScope scope,ContextStateStore.Snapshot snapshot,long expectedStoredVersion){
        checkScope(scope);var previous=staged.get(scope.key());long expected=previous==null?expectedStoredVersion:previous.expectedVersion();
        staged.put(scope.key(),new ContextStateStore.Candidate(expected,new ContextStateStore.Snapshot(scope,expected+1,snapshot.epoch(),snapshot.prefixVersion(),snapshot.lastSuccess(),snapshot.data())));
    }
    public synchronized void commit(ContextStateStore store){
        check();for(var c:staged.values())store.commit(c);
        // Marking committed happens after the caller's transaction succeeds, never here.
    }
    public synchronized void completed(){if(aborted)throw new ContextLimitException();committed=true;}
    public synchronized void abort(){aborted=true;staged.clear();}
    public synchronized int stagedCount(){return staged.size();}
    private void checkScope(ContextScope scope){check();if(!owner.equals(scope.owner())||!session.equals(scope.session()))throw new SecurityException("Context work scope mismatch");}
}
