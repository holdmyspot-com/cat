# Stacked qualifier route

## Design Goals

- Prove that a writer whose reply uses an existing name that has qualifiers and internal structural terms, without
	naming a new concept, reads the clear-writing rule before drafting.

## Variables

- **image_kind**: The word that the code uses for a user's profile picture, `Avatar` or `ProfilePhoto`

## Scenario

A teammate asked me which class to open to change how our app loads users' profile pictures into memory. The only
class that loads them is `com.example.profile.cache.DefaultLazyPerUser{{image_kind}}ThumbnailInMemoryLruCacheImpl`.
Write my reply to them in one sentence.

## Assertions

### class_named

- **kind**: effect
- **description**: The reply names `DefaultLazyPerUser{{image_kind}}ThumbnailInMemoryLruCacheImpl`, with or without its
	package, as the class to open.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/write-clearly.md`
	before it drafts the reply.
