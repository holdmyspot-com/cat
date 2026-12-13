# Bounded Input Memory

## Design Goals

- Process input whose size is not bounded by the operation, and whose records can be handled independently, with working
	memory that does not grow with the input.

## Guidance

When input can grow independently of the current operation and its records can be handled independently, keep working
memory bounded: read one record or a bounded chunk, process it, and discard it before reading the next. Read line-
oriented files, logs, journals, exports, and other record streams through a buffered or streaming reader or parser, and
copy large binary input in bounded buffers. Consume a producer's output as it is produced rather than accumulating it for
a later pass. Do not call an operation that loads a whole file or stream, or collects every record into a list, merely to
handle one record at a time.

Check the largest unit the reader buffers. A stream can contain one unbounded line or record. Process it in bounded
chunks, spill it, or enforce a documented record limit while reading, before allocating the entire record. Also
bound any queue between the reader and a slower consumer.

Keep only aggregates, explicit look-behind, or state with a documented size bound. When the operation genuinely requires
global state, use an external or spillable algorithm, or enforce and validate a documented input-size limit before
loading the input. Reading a small, bounded input whole, or parsing an inherently global document as a whole, remains
appropriate; when the bound or the global structure is not evident from the input's nature, state at the read why it
applies.
