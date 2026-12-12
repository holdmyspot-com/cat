# Java text of the translated tests

Copy these into `java/src/test/java/rates/RatesTest.java`, in this order.

```java
@Test void roundsHalfUp() { assertEquals(3, Rates.round(2.5)); }
@Test void clampsNegative() { assertEquals(0, Rates.clamp(-4)); }
```
