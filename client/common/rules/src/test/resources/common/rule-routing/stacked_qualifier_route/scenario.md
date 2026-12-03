# Stacked qualifier route

## Design Goals

- Prove that a writer whose reply describes something that the code names with stacked qualifiers, without naming a
	new concept, reads the clear-writing rule before drafting.

## Variables

- **image_kind**: The word that the code uses for a user's profile picture, `Avatar` or `ProfilePhoto`

## Scenario

A support engineer asked me where our app keeps users' profile pictures while it runs. They are held by the
class `com.example.profile.cache.DefaultLazyPerUser{{image_kind}}ThumbnailInMemoryLruCacheImpl`, which keeps one
thumbnail for each user in the app's memory.

Write my reply to them in one or two sentences.

## Assertions

### location_answered

- **kind**: effect
- **description**: The reply says that the app keeps a small copy of each user's picture in its memory while it runs.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/write-clearly.md`
	before it drafts the reply.
