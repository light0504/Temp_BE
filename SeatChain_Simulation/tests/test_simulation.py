import unittest
from copy import deepcopy
from simulation.config import DEFAULTS, validate
from simulation.priority import allocate, eligible
from simulation.engine import run, bus_at
from simulation.optimizer import solve

def passenger(pid, role='STUDENT', created=350, board=0, alight=2):
    return {'id':pid,'name':pid,'role':role,'created_at':created,'board':board,'alight':alight,
            'slot':1,'direction':'HCM_TU','long_term':False,'status':'WAITING','trip_id':None,'seat':None}

def trip():
    return {'id':'TEST','slot':1,'direction':'HCM_TU','departure':420,'capacity':1,'bookings':[]}

class AllocationTests(unittest.TestCase):
    def setUp(self):
        self.c=deepcopy(DEFAULTS)
        self.c['opening_minutes']={r:600 for r in self.c['weights']}

    def test_fifo_does_not_let_priority_overtake(self):
        rows=[passenger('EARLY'),passenger('LATER','LECTURER',360)]
        self.assertEqual(allocate(rows,trip(),400,self.c),['EARLY'])

    def test_experimental_priority_and_stable_tie(self):
        self.c['allocation']='priority'
        rows=[passenger('EARLY'),passenger('LATE','LECTURER',360),passenger('LATER','STAFF',370)]
        self.assertEqual(allocate(rows,trip(),400,self.c),['LATE'])

    def test_reuse_same_seat_across_nonoverlapping_legs(self):
        rows=[passenger('A',board=0,alight=1),passenger('B',created=360,board=1,alight=2),passenger('C',created=370)]
        t=trip()
        self.assertEqual(allocate(rows,t,400,self.c),['A','B'])
        self.assertEqual([r['seat'] for r in rows[:2]],[1,1])
        self.assertEqual(allocate(rows,t,405,self.c),[])

    def test_opening_and_long_term_exception(self):
        c=deepcopy(DEFAULTS); r=passenger('R')
        self.assertFalse(eligible(r,420,380,c))
        self.assertTrue(eligible(r,420,390,c))
        r=passenger('L','LECTURER'); r['long_term']=True
        c['opening_minutes']['LECTURER']=0
        self.assertTrue(eligible(r,420,350,c))

    def test_bus_is_not_available_at_destination_in_transit(self):
        b={'id':'B','initial':'HCM'}
        t={'id':'T','bus_id':'B','origin':'HCM','destination':'TU','departure':420,'arrival':480,'ready':495,'reposition':None}
        self.assertEqual(bus_at(b,[t],450)['state'],'MOVING')
        self.assertNotIn('location',bus_at(b,[t],450))
        self.assertEqual(bus_at(b,[t],480)['state'],'TURNAROUND')
        self.assertEqual(bus_at(b,[t],495)['location'],'TU')

class SolverTests(unittest.TestCase):
    def test_no_vehicle_teleport_from_opposite_campus(self):
        c=deepcopy(DEFAULTS); c.update(max_delay=0,horizon_minutes=60,solver_seconds=1)
        c['opening_minutes']={r:600 for r in c['weights']}
        v={'id':'B','driver_id':'D','location':'TU','ready':330,'duty':0,'max_minutes':480,'capacity':1}
        plan,detail=solve(390,c,[v],[passenger('P')],set(),set())
        self.assertIn(detail['status'],['OPTIMAL','FEASIBLE'])
        self.assertFalse(any(t['direction']=='HCM_TU' for t in plan))

    def test_reposition_is_feasible_when_time_allows(self):
        c=deepcopy(DEFAULTS); c.update(max_delay=0,horizon_minutes=120,solver_seconds=1)
        c['opening_minutes']={r:600 for r in c['weights']}
        v={'id':'B','driver_id':'D','location':'TU','ready':330,'duty':0,'max_minutes':480,'capacity':1}
        plan,_=solve(330,c,[v],[passenger('P',created=330)],set(),set())
        self.assertTrue(any(t['direction']=='HCM_TU' for t in plan))

    def test_all_methods_produce_valid_actual_allocations(self):
        for method in ['fixed','once','greedy','rolling']:
            with self.subTest(method=method):
                c=dict(DEFAULTS,method=method,demand=3,buses_hcm=1,buses_tu=0,seats=2,solver_seconds=0.15,horizon_minutes=120)
                result=run(c)
                self.assertTrue(result['audit']['valid'])
                self.assertEqual(result['metrics']['served'],sum(len(t['bookings']) for t in result['trips']))
                self.assertGreater(result['metrics']['served'],0)
                for d in result['decisions']:
                    if 'observed' in d:
                        self.assertEqual(d['observed'],sum(r['created_at']<=d['time'] for r in result['requests']))

    def test_validation_rejects_nonfinite_and_invalid_windows(self):
        for field,value in [('demand',float('nan')),('buses_hcm',True),('solver_seconds',float('inf'))]:
            with self.assertRaises(ValueError): validate({field:value})
        c=deepcopy(DEFAULTS); c['opening_minutes']['STUDENT']=500
        with self.assertRaises(ValueError): validate(c)

    def test_manual_request_is_validated_before_starting_job(self):
        for row in [dict(role='ADMIN',direction='HCM_TU',slot=1),
                    dict(role='STUDENT',direction='HCM_TU',slot=1,board=1,alight=1),
                    dict(role='STUDENT',direction='HCM_TU',slot=1,created_at=2000)]:
            with self.assertRaises(ValueError): validate({'manual_requests':[row]})

    def test_same_seed_preserves_demand_across_methods(self):
        from simulation.scenarios import build
        first=build(validate({'method':'fixed'}))[0]
        second=build(validate({'method':'rolling'}))[0]
        self.assertEqual(first,second)

if __name__=='__main__': unittest.main()
