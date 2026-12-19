# Files API: share links

`POST /v2/share-links` creates a link that downloads a stored file. Its JSON body has these fields:

| Field        | Type    | Required | Meaning                                                                          |
|--------------|---------|----------|----------------------------------------------------------------------------------|
| `file_id`    | string  | yes      | The file that the link downloads.                                                |
| `expires_at` | integer | no       | When the link stops working, in whole seconds since 1970-01-01T00:00:00Z (Unix time). Without it, the link never expires. |

The response body is `{"url": "<link>"}`. A body whose `expires_at` is not an integer is rejected with status 400.
