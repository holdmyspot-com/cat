## Logging

## Design Goals

- Attribute each log entry to the actual emitting class without retaining unnecessary static logger state.

## Guidance

Use a non-static logger instance field. A non-final class uses `LoggerFactory.getLogger(getClass())`; a `final` class
uses its class literal. In a static method, create the logger locally when needed. Do not declare static logger fields.
