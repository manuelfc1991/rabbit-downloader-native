
import os
from PIL import Image

# Configuration
source_image_path = r"C:\Users\hplap\.gemini\antigravity\brain\6839f041-8ecc-4f0c-9ef5-6cd5d1e43bca\uploaded_image_1768881565508.png"
res_path = r"c:\Users\hplap\Desktop\CRM\newApp\native_android\app\src\main\res"

mipmap_sizes = {
    "mipmap-mdpi": (48, 48),
    "mipmap-hdpi": (72, 72),
    "mipmap-xhdpi": (96, 96),
    "mipmap-xxhdpi": (144, 144),
    "mipmap-xxxhdpi": (192, 192)
}

try:
    # Function to resize and center image on a transparent canvas
    def resize_with_padding(original_img, target_size, padding_factor=0.65):
        # target_size is (width, height)
        # padding_factor: 1.0 means full size, 0.65 means 65% size (good for safe zone)
        
        target_w, target_h = target_size
        
        # Calculate new size for the image preserving aspect ratio
        aspect = original_img.width / original_img.height
        
        # Determine strict bounds based on padding factor
        safe_w = int(target_w * padding_factor)
        safe_h = int(target_h * padding_factor)
        
        if aspect > 1:
            new_w = safe_w
            new_h = int(safe_w / aspect)
        else:
            new_h = safe_h
            new_w = int(safe_h * aspect)
            
        resized_img = original_img.resize((new_w, new_h), Image.Resampling.LANCZOS)
        
        # Create new transparent canvas
        final_img = Image.new("RGBA", target_size, (0, 0, 0, 0))
        
        # Center the resized image
        left = (target_w - new_w) // 2
        top = (target_h - new_h) // 2
        
        final_img.paste(resized_img, (left, top))
        return final_img

    img = Image.open(source_image_path)
    
    # 1. Update Legacy Icons
    for folder, size in mipmap_sizes.items():
        folder_path = os.path.join(res_path, folder)
        if not os.path.exists(folder_path):
            os.makedirs(folder_path, exist_ok=True)
        
        # Legacy icons: 75% size to be safe but not too small
        final_legacy = resize_with_padding(img, size, padding_factor=0.55)
        
        final_legacy.save(os.path.join(folder_path, "ic_launcher.png"), "PNG")
        final_legacy.save(os.path.join(folder_path, "ic_launcher_round.png"), "PNG")
        print(f"Updated {folder}")

    # 2. Update Adaptive Icon Foreground
    drawable_path = os.path.join(res_path, "drawable")
    if not os.path.exists(drawable_path):
        os.makedirs(drawable_path, exist_ok=True)
        
    foreground_size = (432, 432)
    # Adaptive icons: 60% size to fit in safe zone (66/108 = 61%)
    final_adaptive = resize_with_padding(img, foreground_size, padding_factor=0.45)
    
    final_adaptive.save(os.path.join(drawable_path, "ic_launcher_foreground.png"), "PNG")
    final_adaptive.save(os.path.join(drawable_path, "ic_launcher_monochrome.png"), "PNG")
    print("Updated ic_launcher_foreground.png in drawable with padding")

except Exception as e:
    print(f"Error processing image: {e}")
