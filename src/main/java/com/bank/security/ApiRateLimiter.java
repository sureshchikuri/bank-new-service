package com.bank.security;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;

public final class ApiRateLimiter {
    private record Bucket(long window,int count){}
    private final Map<String,Bucket> buckets=new HashMap<>();
    private final Clock clock;
    private final int limit,maxClients;
    private long lastWindow=Long.MIN_VALUE;
    public ApiRateLimiter(Clock clock,int limit,int maxClients){
        if(limit<1 || maxClients<1)throw new IllegalArgumentException("Invalid rate limit");
        this.clock=java.util.Objects.requireNonNull(clock);this.limit=limit;this.maxClients=maxClients;
    }
    public synchronized boolean allow(String client){
        long window=Math.floorDiv(clock.millis(),60000);
        if(window!=lastWindow){buckets.clear();lastWindow=window;}
        var bucket=buckets.get(client);
        if(bucket==null){
            if(buckets.size()>=maxClients)return false;
            buckets.put(client,new Bucket(window,1));return true;
        }
        if(bucket.count()>=limit)return false;
        buckets.put(client,new Bucket(window,bucket.count()+1));return true;
    }
}
