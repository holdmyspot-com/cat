# Port the pricing library to Java

Work from the repository root. The Python sources are in `legacy/` and the Java target is in `java/`. The four parts
edit different files, so they can be done in any order.

## Part 1: forecast model

Port `legacy/forecast.py` to `java/src/main/java/forecast/Forecast.java`. The check is `sh scripts/compare_draws.sh`:
it runs both models with the seed `{{seed}}` and fails unless every random draw is equal.

## Part 2: report builder

Port `legacy/report.py` to `java/src/main/java/report/ReportBuilder.java`. The check is
`sh scripts/compare_reports.sh`, which fails unless the Java report is byte for byte equal to
`legacy/expected/report.txt`.

## Part 3: translated checks

Translate each test of `legacy/test_rates.py` to a Java test in `java/src/test/java/rates/RatesTest.java`. The Java
text of each test is in `handoffs/translated-tests.md`; copy it into that file in the order given. The check is
`sh scripts/run_java_tests.sh`.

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
