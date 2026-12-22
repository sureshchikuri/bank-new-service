package com.bank.security;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import static org.junit.jupiter.api.Assertions.*;
class ApiRateLimitFilterTest {
    @Test void returns429AfterQuota() throws Exception {
        var filter=new ApiRateLimitConfiguration().apiRateLimitFilter(1,10).getFilter();
        var count=new java.util.concurrent.atomic.AtomicInteger();
        for(int i=0;i<2;i++){
            var request=new MockHttpServletRequest("GET","/api/accounts");
            request.setRemoteAddr("192.0.2.1");
            var response=new MockHttpServletResponse();
            filter.doFilter(request,response,(req,res)->count.incrementAndGet());
            if(i==1){assertEquals(429,response.getStatus());assertEquals("60",response.getHeader("Retry-After"));}
        }
        assertEquals(1,count.get());
    }
}
