package com.bank.security;
import java.time.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ApiRateLimiterTest {
    @Test void capacityAndWindowReset(){
        var instant=new java.util.concurrent.atomic.AtomicReference<>(Instant.EPOCH);
        Clock clock=new Clock(){
            public ZoneId getZone(){return ZoneOffset.UTC;}
            public Clock withZone(ZoneId zone){return this;}
            public Instant instant(){return instant.get();}
        };
        var limiter=new ApiRateLimiter(clock,2,2);
        assertTrue(limiter.allow("a"));assertTrue(limiter.allow("a"));assertFalse(limiter.allow("a"));
        assertTrue(limiter.allow("b"));assertFalse(limiter.allow("c"));
        instant.set(Instant.EPOCH.plusSeconds(60));
        assertTrue(limiter.allow("a"));assertTrue(limiter.allow("c"));
    }
    @Test void concurrentRequestsCannotExceedLimit() throws Exception {
        var limiter=new ApiRateLimiter(Clock.fixed(Instant.EPOCH,ZoneOffset.UTC),10,100);
        try(var pool=Executors.newFixedThreadPool(8)){
            var tasks=new java.util.ArrayList<Callable<Boolean>>();
            for(int i=0;i<100;i++)tasks.add(()->limiter.allow("same"));
            int accepted=0;
            for(var result:pool.invokeAll(tasks))if(result.get())accepted++;
            assertEquals(10,accepted);
        }
    }
}
