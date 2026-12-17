#pragma once
#import <UIKit/UIKit.h>

// Both the launcher and editor finish committed save transactions before use.
void PvzRecoverIosSaveEdits(NSURL* directory);
UIViewController* PvzCreateIosSaveEditor(NSURL* directory);
void PvzShareIosItems(UIViewController* presenter, NSArray* items, UIView* anchor);
