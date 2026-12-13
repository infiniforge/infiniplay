package com.infiniplay

import org.junit.Assert.*
import org.junit.Test

class SessionStartupTest {
 @Test fun retriesOnlyAnUnacknowledgedProcessStartupTimeout() {
  assertTrue(SessionStartup.shouldFallback(10000,false,false))
  assertFalse(SessionStartup.shouldFallback(7999,false,false))
  assertFalse(SessionStartup.shouldFallback(10000,true,false))
  assertFalse(SessionStartup.shouldFallback(10000,false,true))
  assertFalse(SessionStartup.shouldFallback(10000,true,true))
 }
}
