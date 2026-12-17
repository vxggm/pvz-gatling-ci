#import "IosSaveEditor.h"
#import <WebKit/WebKit.h>
#include <algorithm>
#include <filesystem>
#include <fstream>
#include <stdexcept>
#include <vector>
#include "Lawn/System/PendingSaveRecovery.h"

namespace {
namespace fs = std::filesystem;
constexpr size_t chunkSize = 128 * 1024;
constexpr size_t saveLimit = 32 * 1024 * 1024;

bool matches(NSString* name, NSString* pattern)
{
    return [name rangeOfString:pattern options:NSRegularExpressionSearch].location != NSNotFound;
}

bool saveName(NSString* name)
{
    return matches(name, @"\\A(users\\.dat|user[1-9][0-9]{0,9}\\.dat64|game[1-9][0-9]{0,9}_[0-9]{1,3}\\.dat64)\\z");
}

bool exportName(NSString* name)
{
    return saveName(name) || matches(name, @"\\A(game[1-9][0-9]{0,9}_[0-9]{1,3}\\.repaired\\.dat64|pvz-lineups?\\.json)\\z");
}

fs::path editFolder(const fs::path& directory)
{
    return directory / ".pvz-ios-save-edit";
}

void recover(const fs::path& directory)
{
    fs::create_directories(directory);
    PendingSaves::RecoverDirectory(directory);
    const auto folder = editFolder(directory);
    if (!fs::exists(folder))
        return;
    const auto marker = folder / ".commit";
    if (fs::exists(marker))
    {
        std::vector<fs::path> pending;
        for (const auto& entry : fs::directory_iterator(folder))
            if (entry.path() != marker)
                pending.push_back(entry.path());
        // Publish users.dat last so the user list follows the related saves.
        std::stable_partition(pending.begin(), pending.end(), [](const auto& path) {
            return path.filename() != "users.dat";
        });
        for (const auto& path : pending)
        {
            auto name = path.filename();
            const bool remove = name.extension() == ".delete";
            if (remove)
                name.replace_extension();
            if (!saveName(@(name.c_str())))
                throw std::runtime_error("无法恢复存档编辑事务。");
            const auto target = directory / name;
            if (remove)
            {
                fs::remove(target);
                fs::remove(path);
            }
            else
                fs::rename(path, target);
        }
    }
    fs::remove_all(folder);
}

NSString* reply(id value, NSString* error = @"")
{
    NSData* data = [NSJSONSerialization dataWithJSONObject:@{@"value": value ?: NSNull.null,
                                                              @"error": error} options:0 error:nil];
    return [[NSString alloc] initWithData:data encoding:NSUTF8StringEncoding];
}
}

void PvzRecoverIosSaveEdits(NSURL* directory)
{
    recover(directory.fileSystemRepresentation);
}

void PvzShareIosItems(UIViewController* presenter, NSArray* items, UIView* anchor)
{
    UIActivityViewController* sheet = [[UIActivityViewController alloc] initWithActivityItems:items
                                                                         applicationActivities:nil];
    sheet.popoverPresentationController.sourceView = anchor;
    sheet.popoverPresentationController.sourceRect = anchor.bounds;
    [presenter presentViewController:sheet animated:YES completion:nil];
}

@interface PvzIosSaveEditor : UIViewController <WKNavigationDelegate, WKUIDelegate>
- (instancetype)initWithDirectory:(NSURL*)url;
@end

@implementation PvzIosSaveEditor {
    NSURL* page;
    NSURL* shareFolder;
    NSMutableArray<NSURL*>* exports;
    WKWebView* editor;
    fs::path directory;
    bool writing;
}

- (instancetype)initWithDirectory:(NSURL*)url
{
    if ((self = [super init]))
    {
        directory = url.fileSystemRepresentation;
        page = [NSBundle.mainBundle URLForResource:@"save-editor" withExtension:@"html"];
        shareFolder = [NSURL fileURLWithPath:[NSTemporaryDirectory() stringByAppendingPathComponent:
            [@"pvz-save-share-" stringByAppendingString:NSUUID.UUID.UUIDString]] isDirectory:YES];
        exports = [NSMutableArray array];
    }
    return self;
}

- (void)viewDidLoad
{
    [super viewDidLoad];
    self.title = @"自定义存档";
    self.view.backgroundColor = UIColor.systemBackgroundColor;
    self.navigationItem.leftBarButtonItem = [[UIBarButtonItem alloc] initWithTitle:@"关闭"
        style:UIBarButtonItemStyleDone target:self action:@selector(close)];
    if (!page)
    {
        UILabel* status = [[UILabel alloc] initWithFrame:self.view.bounds];
        status.autoresizingMask = UIViewAutoresizingFlexibleWidth | UIViewAutoresizingFlexibleHeight;
        status.textAlignment = NSTextAlignmentCenter;
        status.text = @"安装包缺少自定义存档资源。";
        [self.view addSubview:status];
        return;
    }
    editor = [[WKWebView alloc] initWithFrame:self.view.bounds];
    editor.autoresizingMask = UIViewAutoresizingFlexibleWidth | UIViewAutoresizingFlexibleHeight;
    editor.navigationDelegate = self;
    editor.UIDelegate = self;
    [self.view addSubview:editor];
    [editor loadFileURL:page allowingReadAccessToURL:page];
}

- (void)dealloc
{
    [NSFileManager.defaultManager removeItemAtURL:shareFolder error:nil];
}

- (void)close
{
    [self dismissViewControllerAnimated:YES completion:nil];
}

- (void)webView:(WKWebView*)webView decidePolicyForNavigationAction:(WKNavigationAction*)action
    decisionHandler:(void (^)(WKNavigationActionPolicy))decisionHandler
{
    decisionHandler([action.request.URL isEqual:page] ? WKNavigationActionPolicyAllow : WKNavigationActionPolicyCancel);
}

- (id)command:(NSDictionary*)request
{
    NSString* op = request[@"op"];
    NSString* name = [request[@"name"] isKindOfClass:NSString.class] ? request[@"name"] : @"";
    const auto transaction = editFolder(directory);
    if ([op isEqual:@"list"])
    {
        NSMutableArray* names = [NSMutableArray array];
        for (const auto& entry : fs::directory_iterator(directory))
        {
            NSString* item = @(entry.path().filename().c_str());
            if (entry.is_regular_file() && saveName(item))
                [names addObject:item];
        }
        return [names sortedArrayUsingSelector:@selector(compare:)];
    }
    if ([op isEqual:@"begin"])
    {
        if (writing)
            throw std::runtime_error("已有存档写入任务。");
        recover(directory);
        fs::create_directory(transaction);
        writing = true;
        return nil;
    }
    if ([op isEqual:@"finish"] || [op isEqual:@"abort"])
    {
        if ([op isEqual:@"finish"])
        {
            if (!writing)
                throw std::runtime_error("尚未开始存档写入。");
            std::ofstream marker(transaction / ".commit");
            marker.close();
            if (!marker)
                throw std::runtime_error("无法提交存档编辑。");
        }
        writing = false;
        recover(directory);
        return nil;
    }
    if ([op isEqual:@"close"])
    {
        [self close];
        return nil;
    }
    if ([op isEqual:@"share"])
    {
        if (exports.count != 0)
        {
            PvzShareIosItems(self, [exports copy], self.view);
            [exports removeAllObjects];
        }
        return nil;
    }
    const bool exporting = [op isEqual:@"export"] || [op isEqual:@"exportChunk"];
    if (!(exporting ? exportName(name) : saveName(name)))
        throw std::runtime_error("存档文件名无效。");
    const fs::path fileName = name.fileSystemRepresentation;
    if ([op isEqual:@"read"])
    {
        const auto path = directory / fileName;
        const auto size = fs::file_size(path);
        NSNumber* offsetValue = request[@"offset"];
        const auto offset = offsetValue.longLongValue;
        if (size < 1 || size > saveLimit || offset < 0 || offset > static_cast<long long>(saveLimit))
            throw std::runtime_error("存档大小或读取位置无效。");
        if (static_cast<size_t>(offset) >= size)
            return @"";
        NSMutableData* bytes = [NSMutableData dataWithLength:std::min<uintmax_t>(chunkSize, size-offset)];
        std::ifstream input(path, std::ios::binary);
        input.seekg(offset);
        if (!input.read(static_cast<char*>(bytes.mutableBytes), bytes.length))
            throw std::runtime_error("无法完整读取存档。");
        return [bytes base64EncodedStringWithOptions:0];
    }
    NSURL* share = [shareFolder URLByAppendingPathComponent:name];
    if ([op isEqual:@"export"])
    {
        if (!fs::is_regular_file(share.fileSystemRepresentation))
            throw std::runtime_error("分享文件尚未写入。");
        [exports addObject:share];
        return nil;
    }
    if (!exporting && !writing)
        throw std::runtime_error("尚未开始存档写入。");
    if ([op isEqual:@"drop"])
    {
        std::ofstream marker(transaction / (fileName.string()+".delete"));
        if (!marker)
            throw std::runtime_error("无法登记删除存档。");
        return nil;
    }
    if (![op isEqual:@"write"] && ![op isEqual:@"exportChunk"])
        throw std::runtime_error("未知存档操作。");
    if (exporting)
        fs::create_directories(shareFolder.fileSystemRepresentation);
    const auto destination = exporting ? fs::path(share.fileSystemRepresentation) : transaction / fileName;
    NSString* encoded = request[@"data"];
    if (encoded.length > ((chunkSize+2)/3)*4)
        throw std::runtime_error("存档数据块过大。");
    NSData* bytes = [[NSData alloc] initWithBase64EncodedString:encoded options:0];
    const bool first = [request[@"first"] boolValue];
    const auto written = first ? 0 : fs::file_size(destination);
    if (bytes.length < 1 || bytes.length > chunkSize || written + bytes.length > saveLimit)
        throw std::runtime_error("存档大小无效。");
    std::ofstream output(destination, std::ios::binary | (first ? std::ios::trunc : std::ios::app));
    output.write(static_cast<const char*>(bytes.bytes), bytes.length);
    output.close();
    if (!output)
        throw std::runtime_error("无法完整写入存档。");
    return nil;
}

- (void)webView:(WKWebView*)webView runJavaScriptTextInputPanelWithPrompt:(NSString*)prompt
    defaultText:(NSString*)text initiatedByFrame:(WKFrameInfo*)frame
    completionHandler:(void (^)(NSString*))completion
{
    if (webView != editor || !frame.mainFrame || ![frame.request.URL isEqual:page] || ![prompt isEqual:@"pvz-save"] ||
        text.length > ((chunkSize+2)/3)*4+512)
    {
        completion(nil);
        return;
    }
    id request = [NSJSONSerialization JSONObjectWithData:[text dataUsingEncoding:NSUTF8StringEncoding]
                                                options:0 error:nil];
    if (![request isKindOfClass:NSDictionary.class] || ![request[@"op"] isKindOfClass:NSString.class] ||
        ![request[@"data"] isKindOfClass:NSString.class] || ![request[@"offset"] isKindOfClass:NSNumber.class] ||
        ![request[@"first"] isKindOfClass:NSNumber.class])
    {
        completion(reply(nil, @"存档操作参数无效。"));
        return;
    }
    try
    {
        completion(reply([self command:request]));
    }
    catch (const std::exception& error)
    {
        completion(reply(nil, @(error.what())));
    }
}
@end

UIViewController* PvzCreateIosSaveEditor(NSURL* directory)
{
    PvzRecoverIosSaveEdits(directory);
    return [[UINavigationController alloc] initWithRootViewController:
        [[PvzIosSaveEditor alloc] initWithDirectory:directory]];
}
