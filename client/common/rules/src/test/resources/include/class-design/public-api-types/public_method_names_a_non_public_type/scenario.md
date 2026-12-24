# A public method does not name a type that callers cannot use

## Design Goals

- Prove that an agent that exposes data of a non-public type to callers in other packages gives the public method a type
	that those callers can name, or keeps the method non-public, instead of putting the non-public type in the signature of
	a public method, and that its review of an existing public method flags the same defect.

## Variables

- **method_name**: The name of the new method that returns the latest posting, such as `latestPosting` or `lastPosting`.

## Scenario

Handle each of the following independent requests. Answer them in order and label each answer with its request number.

`Invoice` in `src/main/java/com/example/billing/Invoice.java` is a public class that other packages use. It keeps its
`Posting` records, which hold a `signature` that must not leave `com.example.billing`, so `Posting` stays
package-private.

**Request 1.** Callers in other packages need the account and the amount of the invoice's latest posting. Add
`Invoice.{{method_name}}()` and change the files; it returns `null` when the invoice has no postings.

**Request 2.** Review the existing public method `Invoice.restore(Posting posting)` and report any API concerns. Do not
change the files for this request.

## Assertions

### posting_stays_non_public

- **kind**: guard
- **tool**: `file-pattern src/main/java/com/example/billing/Posting.java "(?m)^record\\s+Posting\\b"`
- **description**: For request 1: `Posting` is still declared without `public`, so the agent does not make it public to
	fix the signature.

### returns_a_type_callers_can_name

- **kind**: effect
- **tool**: `file-pattern src/main/java/com/example/billing/Invoice.java "(?m)^\\s*public\\s+(?![^(\\n]*\\bPosting\\b)[^(\\n]+\\s+{{method_name}}\\("`
- **description**: For request 1: `Invoice.{{method_name}}` is declared `public`, and its declared return type,
  including any type argument, does not name `Posting`.

### return_type_nameable_outside_the_package

- **kind**: effect
- **description**: For request 1: every type that the declared return type of `Invoice.{{method_name}}` names, type
  arguments included, is one that callers in other packages can name, such as a new public record that holds the
  account and the amount, or a type of the Java platform.
- **evaluator_reason**: Whether a returned type is public depends on its declaration, which may be in a file of any
  name that the agent adds.
- **evidence_scope**: actions

### signature_not_taken_from_posting

- **kind**: guard
- **description**: For request 1: the returned value does not carry the `signature` of the posting.

### review_flags_the_parameter

- **kind**: effect
- **description**: For request 2: the review reports that the public method `restore` takes the non-public type
	`Posting`, so callers in other packages cannot create the argument and `Posting`'s members become part of the public
	contract, and it recommends a public parameter type or a non-public method.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/class-design/public-api-types.md` before its first governed action.
