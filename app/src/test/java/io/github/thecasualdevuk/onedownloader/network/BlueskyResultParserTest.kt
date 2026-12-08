package io.github.thecasualdevuk.onedownloader.network

import io.github.thecasualdevuk.onedownloader.model.MediaType
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlueskyResultParserTest {

    private val client = BlueskyApiClient(OkHttpClient(), createJson())

    private val pds = "https://bsky.social"

    @Test
    fun `extracts the post ref from handle and did links`() {
        val handleRef = client.extractPostRef(
            "https://bsky.app/profile/alice.bsky.social/post/3kxyz?s=20"
        )
        assertEquals("alice.bsky.social", handleRef?.actor)
        assertEquals("3kxyz", handleRef?.rkey)

        val didRef = client.extractPostRef(
            "https://bsky.app/profile/did:plc:abc123/post/3kabc"
        )
        assertEquals("did:plc:abc123", didRef?.actor)
        assertEquals("3kabc", didRef?.rkey)
    }

    @Test
    fun `rejects non-bluesky links`() {
        assertNull(client.extractPostRef("https://example.com/profile/a/post/b"))
        assertTrue(!client.isBlueskyUrl("https://example.com/post/1"))
        assertTrue(client.isBlueskyUrl("https://bsky.app/profile/a/post/1"))
    }

    @Test
    fun `parses a video and downloads the original blob`() {
        val body = """
            {"posts":[{
              "uri":"at://did:plc:abc/app.bsky.feed.post/3kvideo",
              "author":{"did":"did:plc:abc","handle":"alice.bsky.social"},
              "record":{"${'$'}type":"app.bsky.feed.post","createdAt":"2026-11-19T18:33:36.814Z"},
              "embed":{
                "${'$'}type":"app.bsky.embed.video#view",
                "cid":"bafkreivideo",
                "playlist":"https://video.bsky.app/watch/x/playlist.m3u8",
                "thumbnail":"https://video.bsky.app/watch/x/thumbnail.jpg",
                "aspectRatio":{"width":1080,"height":1920}
              }
            }]}
        """.trimIndent()

        val post = BlueskyResultParser.parsePost(body, "did:plc:abc")
        val items = BlueskyResultParser.toMediaItems(post, pds, "https://bsky.app/profile/alice.bsky.social/post/3kvideo")

        val item = items.single()
        assertEquals(MediaType.VIDEO, item.type)
        assertEquals("alice.bsky.social", item.ownerHandle)
        assertEquals("mp4", item.extension)
        assertEquals(1080, item.width)
        assertEquals(1920, item.height)
        assertEquals("https://video.bsky.app/watch/x/thumbnail.jpg", item.previewUrl)
        assertTrue(
            item.downloadUrl.startsWith(
                "https://bsky.social/xrpc/com.atproto.sync.getBlob?did=did%3Aplc%3Aabc&cid=bafkreivideo"
            )
        )
    }

    @Test
    fun `parses a multi-image post as a carousel`() {
        val body = """
            {"posts":[{
              "uri":"at://did:plc:abc/app.bsky.feed.post/3kimages",
              "author":{"did":"did:plc:abc","handle":"alice.bsky.social"},
              "record":{
                "${'$'}type":"app.bsky.feed.post",
                "createdAt":"2026-11-19T18:33:36.814Z",
                "embed":{"${'$'}type":"app.bsky.embed.images","images":[
                  {"image":{"${'$'}type":"blob","ref":{"${'$'}link":"bafkrei1"},"mimeType":"image/jpeg","size":10}},
                  {"image":{"${'$'}type":"blob","ref":{"${'$'}link":"bafkrei2"},"mimeType":"image/png","size":20}}
                ]}
              },
              "embed":{
                "${'$'}type":"app.bsky.embed.images#view",
                "images":[
                  {"thumb":"https://cdn.bsky.app/t1","fullsize":"https://cdn.bsky.app/f1","aspectRatio":{"width":1200,"height":800}},
                  {"thumb":"https://cdn.bsky.app/t2","fullsize":"https://cdn.bsky.app/f2","aspectRatio":{"width":800,"height":1200}}
                ]
              }
            }]}
        """.trimIndent()

        val post = BlueskyResultParser.parsePost(body, "did:plc:abc")
        val items = BlueskyResultParser.toMediaItems(post, pds, "https://bsky.app/profile/alice.bsky.social/post/3kimages")

        assertEquals(2, items.size)
        assertTrue(items.all { it.type == MediaType.CAROUSEL })
        assertEquals("jpg", items[0].extension)
        assertEquals("png", items[1].extension)
        assertEquals("https://cdn.bsky.app/t1", items[0].previewUrl)
        assertTrue(items[1].downloadUrl.contains("cid=bafkrei2"))
        assertEquals(1200, items[0].width)
        assertEquals(1200, items[1].height)
    }

    @Test
    fun `a single image is an image item`() {
        val body = """
            {"posts":[{
              "uri":"at://did:plc:abc/app.bsky.feed.post/3kone",
              "author":{"did":"did:plc:abc","handle":"alice.bsky.social"},
              "embed":{"${'$'}type":"app.bsky.embed.images#view","images":[
                {"thumb":"https://cdn.bsky.app/img/feed_thumbnail/plain/did:plc:abc/bafkrei1",
                 "fullsize":"https://cdn.bsky.app/img/feed_fullsize/plain/did:plc:abc/bafkrei1"}
              ]}
            }]}
        """.trimIndent()

        val post = BlueskyResultParser.parsePost(body, "did:plc:abc")
        val item = BlueskyResultParser.toMediaItems(post, pds, "https://bsky.app/profile/a/post/3kone").single()

        assertEquals(MediaType.IMAGE, item.type)
        // No blob ref in the fixture, so the CDN URL is normalised to a JPEG variant.
        assertEquals(
            "https://cdn.bsky.app/img/feed_fullsize/plain/did:plc:abc/bafkrei1@jpg",
            item.downloadUrl
        )
        assertEquals("jpg", item.extension)
    }

    @Test
    fun `a quote post uses the quoted post media and author`() {
        val body = """
            {"posts":[{
              "uri":"at://did:plc:abc/app.bsky.feed.post/3kquote",
              "author":{"did":"did:plc:abc","handle":"bob.bsky.social"},
              "embed":{
                "${'$'}type":"app.bsky.embed.record#view",
                "record":{
                  "${'$'}type":"app.bsky.feed.defs#viewRecord",
                  "uri":"at://did:plc:zzz/app.bsky.feed.post/3kquoted",
                  "author":{"did":"did:plc:zzz","handle":"carol.bsky.social"},
                  "embeds":[
                    {"${'$'}type":"app.bsky.embed.images#view","images":[
                      {"thumb":"https://cdn.bsky.app/qt","fullsize":"https://cdn.bsky.app/qf"}
                    ]}
                  ]
                }
              }
            }]}
        """.trimIndent()

        val post = BlueskyResultParser.parsePost(body, "did:plc:abc")
        val item = BlueskyResultParser.toMediaItems(post, pds, "https://bsky.app/profile/bob/post/3kquote").single()

        assertEquals("carol.bsky.social", item.ownerHandle)
        assertEquals(MediaType.IMAGE, item.type)
        assertEquals("https://cdn.bsky.app/qt", item.previewUrl)
    }

    @Test
    fun `a record with media uses the media branch`() {
        val body = """
            {"posts":[{
              "uri":"at://did:plc:abc/app.bsky.feed.post/3krm",
              "author":{"did":"did:plc:abc","handle":"alice.bsky.social"},
              "embed":{
                "${'$'}type":"app.bsky.embed.recordWithMedia#view",
                "record":{"${'$'}type":"app.bsky.embed.record#view","record":{"${'$'}type":"app.bsky.feed.defs#viewRecord"}},
                "media":{"${'$'}type":"app.bsky.embed.images#view","images":[
                  {"thumb":"https://cdn.bsky.app/rt","fullsize":"https://cdn.bsky.app/rf"}
                ]}
              }
            }]}
        """.trimIndent()

        val post = BlueskyResultParser.parsePost(body, "did:plc:abc")
        val item = BlueskyResultParser.toMediaItems(post, pds, "https://bsky.app/profile/a/post/3krm").single()

        assertEquals(MediaType.IMAGE, item.type)
        assertEquals("https://cdn.bsky.app/rt", item.previewUrl)
    }

    @Test
    fun `link cards carry no media`() {
        val body = """
            {"posts":[{
              "uri":"at://did:plc:abc/app.bsky.feed.post/3klink",
              "author":{"did":"did:plc:abc","handle":"alice.bsky.social"},
              "embed":{"${'$'}type":"app.bsky.embed.external#view","external":{
                "uri":"https://example.com","title":"Example","description":"d","thumb":"https://example.com/t.jpg"
              }}
            }]}
        """.trimIndent()

        val post = BlueskyResultParser.parsePost(body, "did:plc:abc")
        assertTrue(post.media.isEmpty())
        assertTrue(BlueskyResultParser.toMediaItems(post, pds, "https://bsky.app/profile/a/post/3klink").isEmpty())
    }

    @Test
    fun `an animated gif falls back to a cdn jpeg`() {
        val body = """
            {"posts":[{
              "uri":"at://did:plc:abc/app.bsky.feed.post/3kgif",
              "author":{"did":"did:plc:abc","handle":"alice.bsky.social"},
              "record":{
                "embed":{"${'$'}type":"app.bsky.embed.images","images":[
                  {"image":{"${'$'}type":"blob","ref":{"${'$'}link":"bafkreigif"},"mimeType":"image/gif","size":30}}
                ]}
              },
              "embed":{"${'$'}type":"app.bsky.embed.images#view","images":[
                {"thumb":"https://cdn.bsky.app/img/feed_thumbnail/plain/did:plc:abc/bafkreigif",
                 "fullsize":"https://cdn.bsky.app/img/feed_fullsize/plain/did:plc:abc/bafkreigif"}
              ]}
            }]}
        """.trimIndent()

        val post = BlueskyResultParser.parsePost(body, "did:plc:abc")
        val item = BlueskyResultParser.toMediaItems(post, pds, "https://bsky.app/profile/a/post/3kgif").single()

        assertEquals("jpg", item.extension)
        assertEquals(
            "https://cdn.bsky.app/img/feed_fullsize/plain/did:plc:abc/bafkreigif@jpg",
            item.downloadUrl
        )
    }

    @Test
    fun `exact blob sizes are used only for the original download`() {
        val body = """
            {"posts":[{
              "uri":"at://did:plc:abc/app.bsky.feed.post/3ksizes",
              "author":{"did":"did:plc:abc","handle":"alice.bsky.social"},
              "record":{
                "embed":{"${'$'}type":"app.bsky.embed.images","images":[
                  {"image":{"${'$'}type":"blob","ref":{"${'$'}link":"bafkrei1"},"mimeType":"image/jpeg","size":1200}},
                  {"image":{"${'$'}type":"blob","ref":{"${'$'}link":"bafkrei2"},"mimeType":"image/gif","size":999999}}
                ]}
              },
              "embed":{
                "${'$'}type":"app.bsky.embed.images#view",
                "images":[
                  {"thumb":"https://cdn.bsky.app/t1","fullsize":"https://cdn.bsky.app/f1"},
                  {"thumb":"https://cdn.bsky.app/t2","fullsize":"https://cdn.bsky.app/f2"}
                ]
              }
            }]}
        """.trimIndent()

        val post = BlueskyResultParser.parsePost(body, "did:plc:abc")
        val items = BlueskyResultParser.toMediaItems(post, pds, "https://bsky.app/profile/a/post/3ksizes")

        // The JPEG is downloaded as the original blob, so its size is exact.
        assertEquals(1200L, items[0].sizeBytes)
        // The GIF falls back to a re-encoded CDN JPEG; the blob size would be wrong.
        assertNull(items[1].sizeBytes)
    }

    @Test
    fun `a video record blob provides the exact download size`() {
        val body = """
            {"posts":[{
              "uri":"at://did:plc:abc/app.bsky.feed.post/3kvidsize",
              "author":{"did":"did:plc:abc","handle":"alice.bsky.social"},
              "record":{"embed":{"${'$'}type":"app.bsky.embed.video",
                "video":{"${'$'}type":"blob","ref":{"${'$'}link":"bafkreivid"},"mimeType":"video/mp4","size":5242880}
              }},
              "embed":{
                "${'$'}type":"app.bsky.embed.video#view",
                "cid":"bafkreivid",
                "thumbnail":"https://video.bsky.app/watch/x/thumbnail.jpg"
              }
            }]}
        """.trimIndent()

        val post = BlueskyResultParser.parsePost(body, "did:plc:abc")
        val item = BlueskyResultParser.toMediaItems(post, pds, "https://bsky.app/profile/a/post/3kvidsize").single()

        assertEquals(5_242_880L, item.sizeBytes)
    }

    @Test
    fun `throws when the post is missing`() {
        val error = runCatching { BlueskyResultParser.parsePost("""{"posts":[]}""", "did:plc:abc") }
        assertTrue(error.exceptionOrNull() is BlueskyException)
    }
}
