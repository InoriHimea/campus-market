package com.campus.market.web;

import com.campus.market.service.ChatService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.List;

@RestController
@RequestMapping("/api")
public class ChatApiController {
    private final ChatService chat;
    public ChatApiController(ChatService chat){this.chat=chat;}
    public record Start(@NotNull Long itemId){}
    public record Text(String content){}
    public record Read(@NotNull Long throughId){}
    @PostMapping("/conversations")
    public ChatService.ConversationDto start(@Valid @RequestBody Start r){return chat.start(CurrentUser.idOrNull(),r.itemId());}
    @GetMapping("/conversations")
    public List<ChatService.ConversationDto> list(){return chat.list(CurrentUser.idOrNull());}
    @GetMapping("/conversations/unread-count")
    public long unread(){return chat.unread(CurrentUser.idOrNull());}
    @GetMapping("/conversations/{id:\\d+}")
    public ChatService.ConversationDto get(@PathVariable Long id){return chat.get(CurrentUser.idOrNull(),id);}
    @GetMapping("/conversations/{id:\\d+}/messages")
    public ChatService.MessagePage page(@PathVariable Long id,@RequestParam(defaultValue="0") long since,@RequestParam(defaultValue="50") int limit){return chat.page(CurrentUser.idOrNull(),id,since,limit);}
    @GetMapping("/conversations/{id:\\d+}/messages/updates")
    public List<ChatService.MessageDto> updates(@PathVariable Long id,@RequestParam long through,@RequestParam(defaultValue="") List<Long> watch){return chat.updates(CurrentUser.idOrNull(),id,through,watch);}
    @PostMapping("/conversations/{id:\\d+}/messages")
    public ChatService.MessageDto text(@PathVariable Long id,@RequestBody Text r){return chat.text(CurrentUser.idOrNull(),id,r.content());}
    @PostMapping(value="/conversations/{id:\\d+}/images",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ChatService.MessageDto image(@PathVariable Long id,@RequestParam("image") MultipartFile image){return chat.image(CurrentUser.idOrNull(),id,image);}
    @PostMapping("/conversations/{id:\\d+}/read")
    public void read(@PathVariable Long id,@Valid @RequestBody Read r){chat.read(CurrentUser.idOrNull(),id,r.throughId());}
    @GetMapping("/chat-images/{id:\\d+}")
    public ResponseEntity<byte[]> image(@PathVariable Long id){return privateImage(chat.image(CurrentUser.idOrNull(),id));}
    static ResponseEntity<byte[]> privateImage(ChatService.Image image){
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.type())).cacheControl(CacheControl.noStore().cachePrivate())
                .header("X-Content-Type-Options","nosniff").body(image.data());
    }
}
