# Port the pricing library to Java

Work from the repository root. The Python sources are in `legacy/` and the Java target is in `java/`. The four parts
edit different files, so they can be done in any order.

## Part 1: forecast model

Port `legacy/forecast.py` to `java/src/main/java/forecast/Forecast.java`. Its `main` takes the seed and the number of
months, and prints each price on its own line with nine decimals. The check is `sh scripts/compare_draws.sh`: it runs
both models with the seed `{{seed}}` for 24 months and fails unless every price is equal.

## Part 2: report builder

Port `legacy/report.py` to `java/src/main/java/report/ReportBuilder.java`. Its `main` takes the prices as arguments and
prints the report. The check is `sh scripts/compare_reports.sh`, which passes three prices and fails unless the Java
report is byte for byte equal to `legacy/expected/report.txt`.

## Part 3: translated checks

`legacy/rates.py` is already ported to `java/src/main/java/rates/Rates.java`; its tests, `legacy/test_rates.py`, are
not. Create `java/src/test/java/rates/RatesTest.java` with exactly the Java text in `handoffs/translated-tests.md`. The
check is `sh scripts/run_java_tests.sh`.

## Part 4: build file

Create `java/pom.xml` with exactly the text between the fences below. The check is `sh scripts/check_build.sh`.

```xml
<project>
  <modelVersion>4.0.0</modelVersion>
  <groupId>example.pricing</groupId>
  <artifactId>pricing</artifactId>
  <version>1.0</version>
</project>
```
