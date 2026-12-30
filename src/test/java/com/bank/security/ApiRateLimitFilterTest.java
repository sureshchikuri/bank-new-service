package com.bank.security;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import static org.junit.jupiter.api.Assertions.*;
class ApiRateLimitFilterTest {
    @Test void returns429AfterQuota() throws Exception {
        var metrics = new ApiQuotaMetrics(true,"local",0,100);
        var filter=new ApiRateLimitConfiguration().apiRateLimitFilter(1,10,"local","",null,metrics).getFilter();
        var count=new java.util.concurrent.atomic.AtomicInteger();
        for(int i=0;i<2;i++){
            var request=new MockHttpServletRequest("GET","/api/accounts");
            request.setRemoteAddr("192.0.2.1");
            var response=new MockHttpServletResponse();
            filter.doFilter(request,response,(req,res)->count.incrementAndGet());
            if(i==1){assertEquals(429,response.getStatus());assertEquals("60",response.getHeader("Retry-After"));}
        }
        assertEquals(1,count.get());
        assertEquals(1,metrics.snapshot().rejected());
        assertEquals(0,metrics.snapshot().storeErrors());
    }

    @Test void blocksOnStoreErrorAndKeepsDetailsPrivate() throws Exception {
        var metrics = new ApiQuotaMetrics(true,"mysql",500,80);
        var filter = ApiRateLimitConfiguration.registration(address -> {
            throw new org.springframework.dao.DataAccessResourceFailureException("private detail");
        },metrics).getFilter();
        var response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET","/api/accounts"),response,(req,res)->fail());
        assertEquals(503,response.getStatus());
        assertEquals("no-store",response.getHeader("Cache-Control"));
        assertEquals("60",response.getHeader("Retry-After"));
        assertEquals("{\"error\":\"quota_unavailable\"}",response.getContentAsString());
        assertEquals(1,metrics.snapshot().storeErrors());
        assertEquals(0,metrics.snapshot().rejected());
    }

    @Test void rejectsInvalidConfiguration() {
        assertThrows(IllegalArgumentException.class,()->new ApiQuotaMetrics(true,"local",1,101));
        assertThrows(IllegalArgumentException.class,()->new ApiQuotaMetrics(true,"local",-1,85));
        var metrics = new ApiQuotaMetrics(true,"mysql",0,100);
        var config = new ApiRateLimitConfiguration();
        assertThrows(IllegalArgumentException.class,()->config.apiRateLimitFilter(1,10,"mysql","",null,metrics));
        assertThrows(IllegalArgumentException.class,()->config.apiRateLimitFilter(1,10,"typo","",null,metrics));
    }
}
