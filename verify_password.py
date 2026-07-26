import subprocess
import sys

def verify_password():
    print("=== 用户密码验证工具 ===")
    email = input("请输入用户邮箱: ").strip()
    
    try:
        result = subprocess.run(
            ["psql", "-h", "localhost", "-U", "tripdesigner", "-d", "tripdesigner", "-t", "-c",
             f"SELECT password_hash FROM users WHERE email = '{email}'"],
            capture_output=True,
            text=True
        )
        
        if result.returncode != 0:
            print(f"数据库连接失败: {result.stderr}")
            return
        
        hash_value = result.stdout.strip()
        
        if not hash_value:
            print("未找到该用户")
            return
        
        print(f"\n数据库中存储的密码哈希: {hash_value}")
        print(f"哈希长度: {len(hash_value)}")
        print(f"是否为BCrypt格式: {hash_value.startswith('$2a$') or hash_value.startswith('$2b$') or hash_value.startswith('$2y$')}")
        
        password = input("\n请输入要验证的密码: ").strip()
        
        import bcrypt
        try:
            is_match = bcrypt.checkpw(password.encode('utf-8'), hash_value.encode('utf-8'))
            print(f"\n密码匹配结果: {'✅ 密码正确' if is_match else '❌ 密码不匹配'}")
        except ValueError as e:
            print(f"验证失败: {e}")
            
    except FileNotFoundError:
        print("错误: 未找到psql命令，请确保PostgreSQL客户端已安装")
        print("\n备选方案: 请手动运行以下SQL查询密码哈希:")
        print(f"SELECT password_hash FROM users WHERE email = '{email}';")
        print("\n然后使用在线BCrypt验证工具检查密码是否匹配")

if __name__ == "__main__":
    try:
        import bcrypt
        verify_password()
    except ImportError:
        print("需要安装bcrypt库")
        print("请运行: pip install bcrypt")