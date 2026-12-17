#import <UIKit/UIKit.h>
#import <UniformTypeIdentifiers/UniformTypeIdentifiers.h>
#import <QuartzCore/CAMetalLayer.h>
#import <QuartzCore/CADisplayLink.h>
#include <algorithm>
#import <Metal/Metal.h>
#import <AVFAudio/AVFAudio.h>
#import "IosSaveEditor.h"
#include "../macos/MacWindow.h"
#include "../macos/MacSystem.h"
#include "SexyAppFramework/SexyAppBase.h"
#include "SexyAppFramework/graphics/metal/MetalContext.h"
#include "SexyAppFramework/platform/ApplicationHost.h"
#include "SexyAppFramework/paklib/PakInterface.h"
#include "SexyAppFramework/widget/WidgetManager.h"
#include "SexyAppFramework/widget/EditWidget.h"
#include "SexyAppFramework/misc/KeyCodes.h"
#include <exception>

void Sexy::HostRunMainLoop(SexyAppBase& app)
{
    RunApplicationLoop(app, [](SexyAppBase& current) {
        @autoreleasepool { current.UpdateApp(); }
    });
}
int PvzIosRun(int argc,char** argv);
using namespace Sexy;
static MacWindow* gameWindow;
static UIViewController* controller;
static NSURL* documents() {
    return [NSFileManager.defaultManager URLsForDirectory:NSDocumentDirectory inDomains:NSUserDomainMask].firstObject;
}
static NSURL* gameDataDirectory() {
    return [NSFileManager.defaultManager URLsForDirectory:NSApplicationSupportDirectory inDomains:NSUserDomainMask].firstObject;
}
// A full sideload package runs directly from its signed, read-only bundle.
static NSURL* gameArchive() {
    NSURL* bundled = [NSBundle.mainBundle URLForResource:@"main" withExtension:@"pak64"];
    return bundled ?: [documents() URLByAppendingPathComponent:@"main.pak64"];
}
@interface GameView : UIView <UIKeyInput>
- (UIScreen*)gameScreen;
- (void)updateDisplayPreference:(float)target focused:(BOOL)focused;
- (void)stopDisplayLink;
@end
@implementation GameView {
    CADisplayLink* displayLink;
}
- (UIScreen*)gameScreen {
    return self.window.windowScene.screen ?: self.window.screen ?: UIScreen.mainScreen;
}
- (void)displayTick:(CADisplayLink*)link {
    // The native loop paces simulation and submits Metal frames independently.
    // Keep an active display link to communicate its desired cadence to iOS.
    (void)link;
}
- (void)updateDisplayPreference:(float)target focused:(BOOL)focused {
    const float rate = std::min(target, static_cast<float>(self.gameScreen.maximumFramesPerSecond));
    if (!focused || rate <= 60.0f) {
        displayLink.paused = YES;
        return;
    }
    if (!displayLink) {
        displayLink = [CADisplayLink displayLinkWithTarget:self selector:@selector(displayTick:)];
        [displayLink addToRunLoop:NSRunLoop.mainRunLoop forMode:NSRunLoopCommonModes];
    }
    if (displayLink.preferredFrameRateRange.preferred != rate)
        displayLink.preferredFrameRateRange = CAFrameRateRangeMake(60.0f, rate, rate);
    displayLink.paused = NO;
}
- (void)stopDisplayLink {
    [displayLink invalidate];
    displayLink = nil;
}
+ (Class)layerClass { return CAMetalLayer.class; }
- (void)layoutSubviews {
    [super layoutSubviews];
    if(gameWindow)gameWindow->RefreshGeometry();
}
- (BOOL)canBecomeFirstResponder { return YES; }
- (BOOL)hasText { return YES; }
- (void)insertText:(NSString*)text {
    if(!gameWindow)return;
    for(NSUInteger i=0;i<text.length;i++){
        MacWindowEvent e{};e.kind=MacEventKind::Text;e.text=[text characterAtIndex:i];gameWindow->Emit(e);
    }
}
- (void)deleteBackward {
    if(!gameWindow)return;
    MacWindowEvent e{};e.kind=MacEventKind::Key;e.key=KEYCODE_BACK;e.pressed=true;gameWindow->Emit(e);e.pressed=false;gameWindow->Emit(e);
}
- (void)forward:(NSSet<UITouch*>*)touches phase:(MacEventKind)kind {
    if(!gameWindow)return;
    for(UITouch* t in touches){
        CGPoint p=[t locationInView:self];MacWindowEvent e{};e.kind=kind;e.x=p.x;e.y=p.y;
        e.contact=(uintptr_t)(__bridge void*)t;gameWindow->Emit(e);
    }
}
- (void)touchesBegan:(NSSet<UITouch*>*)t withEvent:(UIEvent*)e { [self forward:t phase:MacEventKind::TouchStart]; }
- (void)touchesMoved:(NSSet<UITouch*>*)t withEvent:(UIEvent*)e { [self forward:t phase:MacEventKind::TouchMove]; }
- (void)touchesEnded:(NSSet<UITouch*>*)t withEvent:(UIEvent*)e { [self forward:t phase:MacEventKind::TouchEnd]; }
- (void)touchesCancelled:(NSSet<UITouch*>*)t withEvent:(UIEvent*)e { [self forward:t phase:MacEventKind::TouchCancel]; }
@end

namespace Sexy {
struct MacWindow::Impl { MacWindowConfig config; GameView* view; std::exception_ptr error; };
MacWindow::MacWindow(const MacWindowConfig& c):impl_(std::make_unique<Impl>()){
    impl_->config=c;gameWindow=this;
    GameView* v=[[GameView alloc] initWithFrame:controller.view.bounds];v.multipleTouchEnabled=YES;
    v.autoresizingMask=UIViewAutoresizingFlexibleWidth|UIViewAutoresizingFlexibleHeight;
    impl_->view=v; [controller.view addSubview:v]; metalLayer=(__bridge void*)v.layer;
    [controller setNeedsUpdateOfScreenEdgesDeferringSystemGestures];
    RefreshGeometry();Focused=true;Visible=true;
}
MacWindow::~MacWindow(){
    gameWindow=nullptr;
    [controller setNeedsUpdateOfScreenEdgesDeferringSystemGestures];
    [impl_->view stopDisplayLink];
    [impl_->view removeFromSuperview];
}
void* IosMetalLayer(NativeWindowHandle w){return w->metalLayer;}
void MacWindow::RefreshGeometry(){
    auto* view=impl_->view;auto* layer=(CAMetalLayer*)view.layer;
    CGFloat scale=view.window.screen.scale ?: UIScreen.mainScreen.scale;
    int w=(int)view.bounds.size.width,h=(int)view.bounds.size.height;
    int dw=(int)llround(view.bounds.size.width*scale),dh=(int)llround(view.bounds.size.height*scale);
    const int limit=impl_->config.iosDrawableHeightLimit;
    if(limit>0&&dh>limit) {
        dw=std::max(1,int(std::llround(double(dw)*limit/dh)));
        dh=limit;
    }
    if(w==Width&&h==Height&&dw==DrawableWidth&&dh==DrawableHeight)return;
    Width=w;Height=h;DrawableWidth=dw;DrawableHeight=dh;layer.contentsScale=scale;layer.drawableSize=CGSizeMake(dw,dh);
    MacWindowEvent e{};e.kind=MacEventKind::Resize;Emit(e);
}
void MacWindow::PumpEvents(){
    @autoreleasepool {
        // A touch can arrive behind several ready UIKit sources. Drain that
        // burst without waiting for future input or starving a game update.
        constexpr int maxSourcesPerUpdate = 16;
        for (int source = 0; source < maxSourcesPerUpdate; ++source)
            if (CFRunLoopRunInMode(kCFRunLoopDefaultMode, 0, true) != kCFRunLoopRunHandledSource)
                break;
        auto* app=gSexyAppBase;
        if (app)
            [impl_->view updateDisplayPreference:static_cast<float>(app->mFrameTiming.mTargetFps) focused:Focused];
        const bool edit=app&&app->mWidgetManager&&dynamic_cast<EditWidget*>(app->mWidgetManager->mFocusWidget);
        if(edit&&!impl_->view.isFirstResponder)[impl_->view becomeFirstResponder];
        if(!edit&&impl_->view.isFirstResponder)[impl_->view resignFirstResponder];
        RethrowCallbackError();
    }
}
void MacWindow::Emit(const MacWindowEvent& e) noexcept{try{if(impl_->config.callback)impl_->config.callback(impl_->config.callbackContext,e);}catch(...){impl_->error=std::current_exception();}}
void MacWindow::RethrowCallbackError(){if(impl_->error)std::rethrow_exception(impl_->error);}
void MacWindow::Show(){Visible=true;}
void MacWindow::SetTitle(const std::string&){}
void MacWindow::Resize(int,int){RefreshGeometry();}
void MacWindow::SetFullscreen(bool){RefreshGeometry();}
void MacWindow::ApplyCursor(MacCursor){}
MacPointerState MacWindow::SamplePointer()const{return {};}
bool MacWindow::BeginMouseSample(std::uint32_t){return false;}
bool MacWindow::Minimized()const{return !Focused;}
double MacWindow::RefreshRate()const{return [impl_->view gameScreen].maximumFramesPerSecond;}
void MacWindow::UpdatePresentation(){RefreshGeometry();}
std::string MacClipboard(const std::string* in){if(in)UIPasteboard.generalPasteboard.string=[NSString stringWithUTF8String:in->c_str()];return UIPasteboard.generalPasteboard.string.UTF8String ?: "";}
std::string MacExecutableDirectory(){return NSBundle.mainBundle.bundlePath.fileSystemRepresentation;}
bool MacDebuggerPresent(){return false;}
bool ShowNativeErrorDialog(const char* msg,const char* title){
    UIAlertController* a=[UIAlertController alertControllerWithTitle:@(title ?: "PvZ") message:@(msg ?: "") preferredStyle:UIAlertControllerStyleAlert];
    [a addAction:[UIAlertAction actionWithTitle:@"确定" style:UIAlertActionStyleDefault handler:nil]];
    [controller presentViewController:a animated:YES completion:nil];return true;
}
}
@interface GameController : UIViewController <UIDocumentPickerDelegate>
@end
@implementation GameController {
    UIButton* play;
    UIButton* pick;
    UIButton* saveEditor;
    UIButton* diagnostics;
    UIButton* settingsButton;
    UILabel* message;
    UISegmentedControl* metalMode;
}
- (void)viewDidLoad {
    [super viewDidLoad];self.view.backgroundColor=UIColor.systemBackgroundColor;
    message=[UILabel new];message.text=@"请选择与这个版本配套的 main.pak64";message.textAlignment=NSTextAlignmentCenter;message.numberOfLines=0;
    pick=[UIButton buttonWithType:UIButtonTypeSystem];[pick setTitle:@"从文件导入 main.pak64" forState:UIControlStateNormal];[pick addTarget:self action:@selector(selectFile) forControlEvents:UIControlEventTouchUpInside];
    play=[UIButton buttonWithType:UIButtonTypeSystem];[play setTitle:@"开始游戏" forState:UIControlStateNormal];[play addTarget:self action:@selector(startGame) forControlEvents:UIControlEventTouchUpInside];
    id<MTLDevice> gpu = MTLCreateSystemDefaultDevice();
    const BOOL supported = [gpu supportsFamily:MTLGPUFamilyApple5];
    BOOL bundled = [NSBundle.mainBundle URLForResource:@"main" withExtension:@"pak64"] != nil;
    if (bundled) {
        message.text = @"游戏资源已就绪";
        pick.hidden = YES;
    }
    if (!supported) {
        message.text = @"此版本需要 A12 级或更新的 GPU。";
        pick.enabled = NO;
    }
    play.enabled = supported && [NSFileManager.defaultManager fileExistsAtPath:gameArchive().path];
    UIStackView* stack=[[UIStackView alloc] initWithArrangedSubviews:@[message,pick]];
    if (SupportsMetal4((__bridge void*)gpu)) {
        metalMode = [[UISegmentedControl alloc] initWithItems:@[@"经典 Metal", @"Metal 4 呈现实验"]];
        metalMode.selectedSegmentIndex = 1;
        metalMode.accessibilityLabel = @"图形后端";
        [stack addArrangedSubview:metalMode];
    }
    [stack addArrangedSubview:play];
    saveEditor=[UIButton buttonWithType:UIButtonTypeSystem];
    [saveEditor setTitle:@"自定义存档" forState:UIControlStateNormal];
    [saveEditor addTarget:self action:@selector(openSaveEditor) forControlEvents:UIControlEventTouchUpInside];
    [stack addArrangedSubview:saveEditor];
    diagnostics=[UIButton buttonWithType:UIButtonTypeSystem];
    [diagnostics setTitle:@"导出诊断信息" forState:UIControlStateNormal];
    [diagnostics addTarget:self action:@selector(shareDiagnostics) forControlEvents:UIControlEventTouchUpInside];
    [stack addArrangedSubview:diagnostics];
    settingsButton=[UIButton buttonWithType:UIButtonTypeSystem];
    [settingsButton setTitle:@"游戏设置" forState:UIControlStateNormal];
    [settingsButton addTarget:self action:@selector(openSettings) forControlEvents:UIControlEventTouchUpInside];
    [stack addArrangedSubview:settingsButton];
    stack.axis=UILayoutConstraintAxisVertical;stack.spacing=12;stack.translatesAutoresizingMaskIntoConstraints=NO;
    [self.view addSubview:stack];[NSLayoutConstraint activateConstraints:@[[stack.centerXAnchor constraintEqualToAnchor:self.view.centerXAnchor],[stack.centerYAnchor constraintEqualToAnchor:self.view.centerYAnchor]]];
}
- (void)openSaveEditor {
    try { [self presentViewController:PvzCreateIosSaveEditor(gameDataDirectory()) animated:YES completion:nil]; }
    catch(const std::exception& error) { message.text=@(error.what()); }
}
- (void)showSettingsError:(NSString*)detail {
    UIAlertController* dialog=[UIAlertController alertControllerWithTitle:@"游戏设置" message:detail
        preferredStyle:UIAlertControllerStyleAlert];
    [dialog addAction:[UIAlertAction actionWithTitle:@"确定" style:UIAlertActionStyleDefault handler:nil]];
    [self presentViewController:dialog animated:YES completion:nil];
}
- (void)openSettings {
    NSURL* folder=gameDataDirectory();
    NSURL* file=[folder URLByAppendingPathComponent:@"settings.json"];
    NSFileManager* manager=NSFileManager.defaultManager;
    NSError* error=nil;
    NSMutableDictionary* settings=[NSMutableDictionary dictionary];
    if ([manager fileExistsAtPath:file.path]) {
        NSData* data=[NSData dataWithContentsOfURL:file options:0 error:&error];
        id parsed=data ? [NSJSONSerialization JSONObjectWithData:data options:NSJSONReadingMutableContainers error:&error] : nil;
        if (![parsed isKindOfClass:NSDictionary.class]) {
            [self showSettingsError:error.localizedDescription ?: @"settings.json 必须包含一个 JSON 对象。"];
            return;
        }
        settings=parsed;
    }
    UIViewController* panel=[UIViewController new];
    panel.title=@"游戏设置";
    panel.view.backgroundColor=UIColor.systemBackgroundColor;
    UIScrollView* scroll=[UIScrollView new];
    scroll.translatesAutoresizingMaskIntoConstraints=NO;
    [panel.view addSubview:scroll];
    UIStackView* fields=[UIStackView new];
    fields.axis=UILayoutConstraintAxisVertical;
    fields.spacing=10;
    fields.translatesAutoresizingMaskIntoConstraints=NO;
    [scroll addSubview:fields];
    UILayoutGuide* safe=panel.view.safeAreaLayoutGuide;
    [NSLayoutConstraint activateConstraints:@[
        [scroll.leadingAnchor constraintEqualToAnchor:safe.leadingAnchor],
        [scroll.trailingAnchor constraintEqualToAnchor:safe.trailingAnchor],
        [scroll.topAnchor constraintEqualToAnchor:safe.topAnchor],
        [scroll.bottomAnchor constraintEqualToAnchor:panel.view.keyboardLayoutGuide.topAnchor],
        [fields.leadingAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.leadingAnchor constant:20],
        [fields.trailingAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.trailingAnchor constant:-20],
        [fields.topAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.topAnchor constant:16],
        [fields.bottomAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.bottomAnchor constant:-16],
        [fields.widthAnchor constraintEqualToAnchor:scroll.frameLayoutGuide.widthAnchor constant:-40]
    ]];
    UISwitch* (^toggle)(NSString*, BOOL) = ^UISwitch*(NSString* name, BOOL value) {
        UILabel* label=[UILabel new];
        label.text=name;
        label.numberOfLines=0;
        UISwitch* control=[UISwitch new];
        control.on=value;
        control.accessibilityLabel=name;
        [control setContentHuggingPriority:UILayoutPriorityRequired forAxis:UILayoutConstraintAxisHorizontal];
        UIStackView* row=[[UIStackView alloc] initWithArrangedSubviews:@[label,control]];
        row.alignment=UIStackViewAlignmentCenter;
        row.distribution=UIStackViewDistributionEqualSpacing;
        [fields addArrangedSubview:row];
        return control;
    };
    id autoValue=settings[@"autoDetectFrameRate"];
    UISwitch* automatic=toggle(@"自动检测屏幕刷新率", ![autoValue isKindOfClass:NSNumber.class] || [autoValue boolValue]);
    NSArray<NSString*>* keys=@[@"targetFps", @"musicVolume", @"sfxVolume"];
    NSArray<NSString*>* labels=@[@"目标帧率", @"音乐音量（0–100）", @"音效音量（0–100）"];
    NSArray<NSNumber*>* defaults=@[@100, @85, @100];
    NSMutableArray<UITextField*>* inputs=[NSMutableArray array];
    for (NSUInteger index=0; index<keys.count; ++index) {
        UILabel* label=[UILabel new];
        label.text=labels[index];
        [fields addArrangedSubview:label];
        UITextField* input=[UITextField new];
        input.borderStyle=UITextBorderStyleRoundedRect;
        input.keyboardType=UIKeyboardTypeNumberPad;
        input.accessibilityLabel=labels[index];
        NSNumber* value=[settings[keys[index]] isKindOfClass:NSNumber.class] ? settings[keys[index]] : defaults[index];
        input.text=value.stringValue;
        [inputs addObject:input];
        [fields addArrangedSubview:input];
    }
    UITextField* fps=inputs.firstObject;
    fps.enabled=!automatic.on;
    [automatic addAction:[UIAction actionWithHandler:^(UIAction* action) {
        fps.enabled=![(UISwitch*)action.sender isOn];
    }] forControlEvents:UIControlEventValueChanged];
    id mutedValue=settings[@"muted"];
    id landscapeValue=settings[@"landscapeUI"];
    id unlockValue=settings[@"unlockAllLevels"];
    UISwitch* muted=toggle(@"静音", [mutedValue isKindOfClass:NSNumber.class] && [mutedValue intValue]>0);
    UISwitch* landscape=toggle(@"使用横板 UI", [landscapeValue isKindOfClass:NSNumber.class] && [landscapeValue boolValue]);
    UISwitch* unlock=toggle(@"全解锁", [unlockValue isKindOfClass:NSNumber.class] && [unlockValue boolValue]);
    UILabel* feedback=[UILabel new];
    feedback.textColor=UIColor.systemRedColor;
    feedback.numberOfLines=0;
    [fields addArrangedSubview:feedback];
    __weak UIViewController* weakPanel=panel;
    UIButton* cancel=[UIButton buttonWithType:UIButtonTypeSystem];
    [cancel setTitle:@"取消" forState:UIControlStateNormal];
    [cancel addAction:[UIAction actionWithHandler:^(UIAction*) {
        [weakPanel dismissViewControllerAnimated:YES completion:nil];
    }] forControlEvents:UIControlEventTouchUpInside];
    panel.navigationItem.leftBarButtonItem=[[UIBarButtonItem alloc] initWithCustomView:cancel];
    UIButton* save=[UIButton buttonWithType:UIButtonTypeSystem];
    [save setTitle:@"保存" forState:UIControlStateNormal];
    [save addAction:[UIAction actionWithHandler:^(UIAction*) {
            for (NSUInteger index=0; index<keys.count; ++index) {
                if (index==0 && automatic.on) continue;
                NSString* text=[inputs[index].text stringByTrimmingCharactersInSet:NSCharacterSet.whitespaceAndNewlineCharacterSet];
                NSScanner* scanner=[NSScanner scannerWithString:text];
                long long integer=0;
                if (![scanner scanLongLong:&integer] || !scanner.isAtEnd ||
                    integer<(index==0 ? 30 : 0) || integer>(index==0 ? 1000000000 : 100)) {
                    feedback.text=[labels[index] stringByAppendingString:@"的数值无效。"];
                    [inputs[index] becomeFirstResponder];
                    return;
                }
                settings[keys[index]]=@(integer);
            }
            settings[@"autoDetectFrameRate"]=@(automatic.on);
            settings[@"muted"]=@(muted.on ? 1 : 0);
            settings[@"landscapeUI"]=@(landscape.on);
            settings[@"unlockAllLevels"]=@(unlock.on);
            NSError* writeError=nil;
            NSData* data=[NSJSONSerialization dataWithJSONObject:settings options:NSJSONWritingPrettyPrinted error:&writeError];
            if (!data || ![manager createDirectoryAtURL:folder withIntermediateDirectories:YES attributes:nil error:&writeError] ||
                ![data writeToURL:file options:NSDataWritingAtomic error:&writeError]) {
                feedback.text=writeError.localizedDescription ?: @"无法保存设置。";
                return;
            }
        [weakPanel dismissViewControllerAnimated:YES completion:nil];
    }] forControlEvents:UIControlEventTouchUpInside];
    panel.navigationItem.rightBarButtonItem=[[UIBarButtonItem alloc] initWithCustomView:save];
    UINavigationController* navigation=[[UINavigationController alloc] initWithRootViewController:panel];
    [self presentViewController:navigation animated:YES completion:nil];
}

- (void)shareDiagnostics {
    UIDevice* device=UIDevice.currentDevice;
    UIScreen* screen=self.view.window.windowScene.screen ?: UIScreen.mainScreen;
    id<MTLDevice> gpu=MTLCreateSystemDefaultDevice();
    NSDictionary* info=NSBundle.mainBundle.infoDictionary;
    id size=nil;
    [gameArchive() getResourceValue:&size forKey:NSURLFileSizeKey error:nil];
    NSString* text=[NSString stringWithFormat:
        @"pvz_perf %@ (%@)\n%@ %@ · %@\nGPU: %@\n屏幕最高刷新率：%ld Hz\n选择的后端：%@\n资源包大小：%@\n%@",
        info[@"CFBundleShortVersionString"] ?: @"?", info[@"CFBundleVersion"] ?: @"?",
        device.systemName, device.systemVersion, device.model, gpu.name ?: @"不可用",
        (long)screen.maximumFramesPerSecond, metalMode && metalMode.selectedSegmentIndex==1 ? @"Metal 4" : @"经典 Metal",
        size ? [NSString stringWithFormat:@"%@ 字节",size] : @"缺少",message.text ?: @""];
    PvzShareIosItems(self,@[text],diagnostics);
}
- (void)selectFile {
    UIDocumentPickerViewController* p=[[UIDocumentPickerViewController alloc] initForOpeningContentTypes:@[UTTypeData] asCopy:YES];p.delegate=self;[self presentViewController:p animated:YES completion:nil];
}
- (void)documentPicker:(UIDocumentPickerViewController*)p didPickDocumentsAtURLs:(NSArray<NSURL*>*)urls {
    NSURL* src=urls.firstObject;if(!src)return;
    if([src.pathExtension caseInsensitiveCompare:@"pak64"]!=NSOrderedSame){message.text=@"请选择 .pak64 文件";return;}
    play.enabled=NO;pick.enabled=NO;message.text=@"正在导入…";
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED,0),^{
        NSFileManager* fm=NSFileManager.defaultManager;NSURL* dest=[documents() URLByAppendingPathComponent:@"main.pak64"];
        NSURL* tmp=[documents() URLByAppendingPathComponent:NSUUID.UUID.UUIDString];NSError* error=nil;
        BOOL ok=[fm copyItemAtURL:src toURL:tmp error:&error];
        if(ok){
            PakInterface archive;
            constexpr bool needsHdMarker = false;
            ok=archive.AddPakFile(tmp.path.fileSystemRepresentation)
                && archive.mPakRecordMap.contains("COMPILED\\ATLASES\\ALMANAC_UI.ATLAS.PNG")
                && archive.mPakRecordMap.contains("COMPILED\\RENDER-HEIGHT.TXT")==needsHdMarker;
            if(!ok)error=[NSError errorWithDomain:@"PvZResourceImport" code:1 userInfo:@{
                NSLocalizedDescriptionKey:@"资源包不完整或版本不匹配。请使用此测试版配套的 main.pak64。"}];
        }
        if(ok){if([fm fileExistsAtPath:dest.path])ok=[fm replaceItemAtURL:dest withItemAtURL:tmp backupItemName:nil options:0 resultingItemURL:nil error:&error];else ok=[fm moveItemAtURL:tmp toURL:dest error:&error];}
        if(!ok)[fm removeItemAtURL:tmp error:nil];
        dispatch_async(dispatch_get_main_queue(),^{self->message.text=ok?@"资源已就绪":error.localizedDescription;self->play.enabled=[fm fileExistsAtPath:dest.path];self->pick.enabled=YES;});
    });
}
- (void)startGame {
    NSURL* data=gameDataDirectory();
    try { PvzRecoverIosSaveEdits(data); }
    catch(const std::exception& error) { message.text=@(error.what());return; }
    AVAudioSession* audio=AVAudioSession.sharedInstance;
    [audio setCategory:AVAudioSessionCategoryAmbient error:nil];[audio setActive:YES error:nil];
    play.enabled=NO;pick.enabled=NO;message.text=@"正在启动…";
    saveEditor.enabled=NO;diagnostics.enabled=NO;settingsButton.enabled=NO;
    metalMode.enabled = NO;
    setenv("PVZ_METAL_MODE", metalMode && metalMode.selectedSegmentIndex == 1 ? "4" : "classic", 1);
    setenv("PVZ_APPDATA_DIR",data.path.fileSystemRepresentation,1);
    NSString* pak=gameArchive().path;setenv("PVZ_IOS_PAK",pak.fileSystemRepresentation,1);
    [self performSelector:@selector(runGame) withObject:nil afterDelay:0.05];
}
- (void)runGame {
    const int result=PvzIosRun(0,nullptr);
    message.text=[NSString stringWithFormat:@"本次游戏已结束（退出码 %d），请重新打开应用。",result];
    saveEditor.enabled=YES;diagnostics.enabled=YES;settingsButton.enabled=YES;
}
- (UIRectEdge)preferredScreenEdgesDeferringSystemGestures {
    return gameWindow ? UIRectEdgeAll : UIRectEdgeNone;
}
- (BOOL)prefersStatusBarHidden{return YES;}
@end
@interface GameDelegate : UIResponder <UIApplicationDelegate>
@property(nonatomic,strong) UIWindow* window;
@end
@implementation GameDelegate
- (BOOL)application:(UIApplication*)app didFinishLaunchingWithOptions:(NSDictionary*)options {
    self.window=[[UIWindow alloc]initWithFrame:UIScreen.mainScreen.bounds];controller=[GameController new];self.window.rootViewController=controller;[self.window makeKeyAndVisible];return YES;
}
- (void)signalFocus:(BOOL)focused {if(gameWindow){gameWindow->Focused=focused;MacWindowEvent e{};e.kind=MacEventKind::Focus;e.focused=focused;gameWindow->Emit(e);}}
- (void)applicationWillResignActive:(UIApplication*)app{[self signalFocus:NO];}
- (void)applicationDidBecomeActive:(UIApplication*)app{[self signalFocus:YES];}
@end
int main(int argc,char** argv){@autoreleasepool{return UIApplicationMain(argc,argv,nil,NSStringFromClass(GameDelegate.class));}}
