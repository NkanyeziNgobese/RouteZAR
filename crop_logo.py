from PIL import Image

def crop_transparent_and_white(image_path):
    img = Image.open(image_path).convert("RGBA")
    data = img.getdata()
    width, height = img.size
    
    min_x, min_y = width, height
    max_x, max_y = 0, 0
    
    found = False
    
    # Iterate through pixels
    for y in range(height):
        for x in range(width):
            r, g, b, a = data[y * width + x]
            # Consider pixel as part of logo if it's not fully transparent and not very close to white
            if a > 10 and (r < 245 or g < 245 or b < 245):
                found = True
                if x < min_x: min_x = x
                if x > max_x: max_x = x
                if y < min_y: min_y = y
                if y > max_y: max_y = y
                
    if found:
        # Add a tiny bit of padding (e.g. 5 pixels) just so we don't clip exact edges of anti-aliasing
        padding = 5
        min_x = max(0, min_x - padding)
        min_y = max(0, min_y - padding)
        max_x = min(width, max_x + padding)
        max_y = min(height, max_y + padding)
        
        cropped_img = img.crop((min_x, min_y, max_x, max_y))
        cropped_img.save(image_path)
        print(f"Cropped image from {width}x{height} to {max_x - min_x}x{max_y - min_y} and saved.")
    else:
        print("No logo pixels found to crop.")

if __name__ == "__main__":
    crop_transparent_and_white("app/src/main/res/drawable/routezar_logo.png")
