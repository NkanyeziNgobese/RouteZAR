import os
from PIL import Image

def generate_legacy_icons(source_image_path):
    # Open the source image
    img = Image.open(source_image_path)
    
    # Define sizes
    sizes = {
        "mdpi": 48,
        "hdpi": 72,
        "xhdpi": 96,
        "xxhdpi": 144,
        "xxxhdpi": 192
    }
    
    base_res_dir = "app/src/main/res"
    
    for density, size in sizes.items():
        # Resize image
        resized_img = img.resize((size, size), Image.Resampling.LANCZOS)
        
        dir_path = os.path.join(base_res_dir, f"mipmap-{density}")
        
        if os.path.exists(dir_path):
            # Save as PNG
            png_path = os.path.join(dir_path, "ic_launcher.png")
            round_png_path = os.path.join(dir_path, "ic_launcher_round.png")
            
            resized_img.save(png_path)
            resized_img.save(round_png_path)
            print(f"Saved {png_path} and {round_png_path}")
            
            # Delete old webp files if they exist
            webp_path = os.path.join(dir_path, "ic_launcher.webp")
            if os.path.exists(webp_path):
                os.remove(webp_path)
                print(f"Removed {webp_path}")
                
            round_webp_path = os.path.join(dir_path, "ic_launcher_round.webp")
            if os.path.exists(round_webp_path):
                os.remove(round_webp_path)
                print(f"Removed {round_webp_path}")

if __name__ == "__main__":
    generate_legacy_icons("app/src/main/res/drawable/routezar_logo.png")
