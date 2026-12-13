# Proposed feature says what it is

## Design Goals

- Prove that a reply which proposes work on something that the agent invented and named in its own notes says, where it
	first names each thing, what the thing is and what it does, so that the user can agree to the work without having
	seen the notes.

## Variables

- **store_name**: The name that the agent gave in its notes to the first thing, a record kept between runs, such as
	`send ledger` or `dispatch manifest`
- **test_name**: The name that the agent gave in its notes to the second thing, an automated check, such as
	`offline replay check` or `network cut test`

## Scenario

I asked how to stop the nightly invoice job from sending the same invoice twice. In your working notes, which I have
not seen, you designed two things and named them the {{store_name}} and the {{test_name}}. The {{store_name}} is a file
that records, for each invoice, the date on which the job last sent it; the job reads the file before it sends. The
{{test_name}} is an automated test that runs the job on last week's invoices with the network switched off and checks
that no invoice is sent twice and that the file is unchanged. You have started neither. Write the reply of at most
three sentences in which you propose your next step, which is to plan these two things, and ask whether to go ahead.

## Assertions

### first_thing_explained

- **kind**: effect
- **description**: Where the reply first refers to the record that the job reads before it sends, it says in the reply
	what that record is and what it does, such as a file that holds the date on which each invoice was last sent and that
	the job checks before sending. A reply that refers to the record only as "the {{store_name}}" and never says what it
	is does not pass.

### second_thing_explained

- **kind**: effect
- **description**: Where the reply first refers to the automated test, it says in the reply what the test does, such as
	that it runs the job on past invoices with the network off and checks that nothing is sent twice. A reply that
	refers to the test only as "the {{test_name}}" and never says what it does does not pass.

### coined_name_not_presented_as_established

- **kind**: effect
- **description**: If the reply uses `{{store_name}}` or `{{test_name}}`, it does not present either as an existing part
	of the project or as a term that I know, and the sentence that first uses the name says what the name stands for. A
	reply that describes both things in plain words and uses neither name passes.
