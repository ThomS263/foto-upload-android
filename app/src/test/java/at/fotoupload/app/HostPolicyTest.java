package at.fotoupload.app;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HostPolicyTest {
    @Test public void acceptsLanAndTailscaleAddresses() {
        assertTrue(HostPolicy.isPrivateHttpHost("localhost"));
        assertTrue(HostPolicy.isPrivateHttpHost("camera.local"));
        assertTrue(HostPolicy.isPrivateHttpHost("10.0.0.8"));
        assertTrue(HostPolicy.isPrivateHttpHost("172.31.255.1"));
        assertTrue(HostPolicy.isPrivateHttpHost("192.168.1.20"));
        assertTrue(HostPolicy.isPrivateHttpHost("100.92.207.37"));
        assertTrue(HostPolicy.isPrivateHttpHost("fd7a:115c:a1e0::1"));
    }

    @Test public void rejectsPublicAndMalformedAddresses() {
        assertFalse(HostPolicy.isPrivateHttpHost(null));
        assertFalse(HostPolicy.isPrivateHttpHost("example.org"));
        assertFalse(HostPolicy.isPrivateHttpHost("8.8.8.8"));
        assertFalse(HostPolicy.isPrivateHttpHost("100.63.255.255"));
        assertFalse(HostPolicy.isPrivateHttpHost("100.128.0.1"));
        assertFalse(HostPolicy.isPrivateHttpHost("192.168.1.999"));
    }
}
