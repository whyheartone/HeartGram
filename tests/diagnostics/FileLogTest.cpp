#include "FileLog.h"
#include <cassert>
#include <thread>
#include <vector>
#include <fstream>
#include <sys/stat.h>
#include <unistd.h>
#include <string>

size_t bytes(const std::string &f) {
    struct stat s{}; assert(stat(f.c_str(), &s)==0); return s.st_size;
}
int main(int argc, char **argv) {
    assert(argc==3);
    std::string dir=argv[1],mode=argv[2],f=dir+"/session-main_net.txt",prev=f+".previous";
    LOGS_ENABLED=true;
    if(mode=="link"){
        std::string sentinel=dir+"/outside"; std::ofstream(sentinel)<<"untouched";
        assert(symlink(sentinel.c_str(), f.c_str()) == 0);
        FileLog::getInstance().init(f); FileLog::e("test");
        assert(bytes(sentinel)==9); return 0;
    }
    if(mode=="blocked"){
        std::string sentinel=dir+"/outside"; std::ofstream(sentinel)<<"untouched";
        assert(symlink(sentinel.c_str(), prev.c_str()) == 0);
        FileLog::getInstance().init(f);
        const std::string body(12000,'b');
        for(int i=0;i<500;i++) FileLog::d("%s",body.c_str());
        assert(bytes(f)<=2*1024*1024 && bytes(sentinel)==9); return 0;
    }
    FileLog::getInstance().init(f);
    if(mode=="reopen") { FileLog::w("after-restart-marker"); }
    else {
        const std::string body(960,'x');
        std::vector<std::thread> v;
        for(int i=0;i<6;i++) v.emplace_back([&,i]{
            for(int j=0;j<2200;j++) FileLog::d("writer=%d seq=%d %s",i,j,body.c_str());
        });
        for(auto &t:v)t.join();
        std::string big(24000,'x'); FileLog::d("%s",big.c_str()); // truncated disk record
        FileLog::e("final-visible-marker");
    }
    assert(bytes(f)<=2*1024*1024 && bytes(prev)<=2*1024*1024 && bytes(prev)>2000000);
    std::ifstream in(f); std::string line,last;
    while(std::getline(in,line)){ assert(line.size()<=8191);last=line;}
    assert(last.find(mode=="reopen"?"after-restart-marker":"final-visible-marker")!=std::string::npos);
    return 0;
}
